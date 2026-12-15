"""Publish an immutable TV release and update feed in the dedicated TV repository."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import quote
import zipfile
import zlib
from github import request, token

ROOT=Path(__file__).resolve().parents[1]
REPO="dddmiku/hongguo-tv"
API="https://api.github.com/repos/"+REPO
DEVICE_MARKER = "assets/device.json"
LICENSE_ASSETS = {
    "assets/licenses/THIRD_PARTY_NOTICES.txt": Path("THIRD_PARTY_NOTICES.md"),
    "assets/licenses/GPL-3.0-only.txt": Path("LICENSES/GPL-3.0-only.txt"),
}
# (ELF class, ARM machine ID). Only the 64-bit build loads libc++_shared.
SUPPORTED_ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
COMMON_LIBRARIES = ("libhongguo_signer.so", "libhongguo_jnidispatch.so", "libEncryptor.so")
SIGNING_CERT="7009c6ca8eedca64e259e16964e4112f6b181aaf7e47d9680a8d05b33af364e8"

def current_release_notes(path, version):
    """Select exactly one version from the chronological release-notes document."""
    text = Path(path).read_text(encoding="utf-8")
    sections = list(re.finditer(r"(?m)^红果客厅 TV (?P<version>[0-9]+\.[0-9]+\.[0-9]+) (?=·)", text))
    selected = [index for index, section in enumerate(sections) if section.group("version") == version]
    if len(selected) != 1:
        raise RuntimeError("当前版本更新说明缺失或重复：" + version)
    index = selected[0]
    end = sections[index + 1].start() if index + 1 < len(sections) else len(text)
    return text[sections[index].start():end].strip() + "\n"


def version():

    source=(ROOT/"app/build.gradle").read_text(encoding="utf-8")
    return re.search(r'versionName\s+"([0-9.]+)"',source).group(1),int(re.search(r'versionCode\s+(\d+)',source).group(1))

def feed(tv_version, code, apk, notes):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+",tv_version) or isinstance(code,bool) or not isinstance(code,int) or code<1:
        raise ValueError("TV 版本号不正确")
    if apk.name!="hongguo-tv-"+tv_version+".APK":raise ValueError("安装包名称与版本不一致")
    digest=hashlib.sha256(apk.read_bytes()).hexdigest()
    platform={"version":tv_version,"versionCode":code,"url":"https://github.com/"+REPO+"/releases/download/v"+tv_version+"/"+apk.name,"size":apk.stat().st_size,"sha256":digest,"notes":notes,"supportedAbis":list(SUPPORTED_ABIS)}
    return {"version":tv_version,"sha256":digest,"notes":notes,"repository":"https://github.com/"+REPO,"platforms":{"android-tv":platform}}

def call(method,path,secret,**kwargs):
    status,data=request(method,API+path,secret,**kwargs)
    if status not in (200,201,204):raise RuntimeError("GitHub 操作失败 HTTP "+str(status))
    return data

def _reject_extra_assets(assets, expected_names):
    """A resumed draft may include documentation, but no other delivery files."""
    for asset in assets:
        name = asset["name"]
        if name in expected_names:
            continue
        lower = name.casefold().rstrip(" .")
        if (lower.endswith((".exe", ".msi", ".msix", ".appx", ".apk", ".apks", ".xapk", ".aab",
                            ".blockmap", ".zip", ".7z", ".rar", ".tar", ".tgz", ".gz", ".bz2", ".xz", ".zst"))
                or lower == "releases"
                or re.search(r"(?:^|[._-])(?:latest|updates?|appcast|feed|manifest|versions?|releases?)"
                             r"(?:[._-].*)?\.(?:json|ya?ml|xml)$", lower)
                or re.search(r"(?:^|[._-])(?:(?:sha-?(?:1|224|256|384|512)|md5)(?:[-_]?sums?)?|checksums?)"
                             r"(?:$|[._-].*\.(?:txt|asc|sig|json)$|\.(?:txt|asc|sig|json)$)", lower)):
            raise RuntimeError("草稿存在额外的安装包、归档、更新清单或校验文件，请核对后重试")


def require_draft(release, expected_names=None):
    if release.get("draft") is not True:
        raise RuntimeError("该版本已公开，拒绝替换已发布资产；应递增版本号")
    if expected_names is not None:
        _reject_extra_assets(release.get("assets", []), expected_names)

def find_release(tag, secret):
    status, release = request("GET", API + "/releases/tags/" + tag, secret)
    if status == 200:
        return release
    if status != 404:
        raise RuntimeError("查询发布版本失败 HTTP " + str(status))
    # The tag endpoint may omit drafts. Reuse the authenticated listing after interruption.
    for page in range(1, 11):
        items = call("GET", f"/releases?per_page=100&page={page}", secret)
        if not isinstance(items, list):
            raise RuntimeError("无法核对发布草稿")
        matches = [item for item in items if item.get("tag_name") == tag]
        if len(matches) > 1:
            raise RuntimeError("该版本存在多个发布，已停止")
        if matches or len(items) < 100:
            return matches[0] if matches else None
    raise RuntimeError("发布列表过长，无法确定版本是否已存在")

def resolve_tag_commit(ref, secret):
    """Read annotations without changing an existing tag or its signature."""
    seen = set()
    for _ in range(8):
        obj = ref.get("object") if isinstance(ref, dict) else None
        if not isinstance(obj, dict) or not re.fullmatch(r"[0-9a-f]{40}", str(obj.get("sha", ""))):
            raise RuntimeError("已有源码标签对象无效")
        if obj.get("type") == "commit":
            return obj["sha"]
        if obj.get("type") != "tag" or obj["sha"] in seen:
            raise RuntimeError("已有源码标签未指向提交")
        seen.add(obj["sha"])
        status, ref = request("GET", API + "/git/tags/" + obj["sha"], secret)
        if status != 200:
            raise RuntimeError("无法核对附注源码标签")
    raise RuntimeError("附注源码标签层级过深")

def verified_assets(release, paths, expected=None):
    _reject_extra_assets(release.get("assets", []), {path.name for path in paths})
    for path in paths:
        assets = [asset for asset in release.get("assets", []) if asset.get("name") == path.name]
        digest = "sha256:" + (expected[path.name] if expected is not None else hashlib.sha256(path.read_bytes()).hexdigest())
        if (len(assets) != 1 or assets[0].get("state") != "uploaded"
                or assets[0].get("size") != path.stat().st_size or assets[0].get("digest") != digest):
            raise RuntimeError("草稿资产未通过完整校验：" + path.name)

def _build_tool(name):
    sdk=os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not sdk:
        properties=ROOT/"local.properties"
        if properties.is_file():
            match=re.search(r"^sdk.dir=(.+)$",properties.read_text(encoding="utf-8"),re.M)
            if match:sdk=match.group(1).strip().replace("\\\\","\\").replace("\\:",":")
    tools=sorted((Path(sdk)/"build-tools").glob("*/" + name)) if sdk else []
    if not tools:raise RuntimeError("找不到 Android SDK 工具 " + name)
    return str(tools[-1])


def verify_signature(apk):
    checked=subprocess.run([_build_tool("apksigner.bat"),"verify","--print-certs",str(apk)],capture_output=True,text=True)
    if checked.returncode!=0 or SIGNING_CERT not in checked.stdout.lower():raise RuntimeError("正式安装包签名不匹配原 TV 版，已停止发布")


def verify_apk_metadata(apk, tv_version, code):
    result = subprocess.run([_build_tool("aapt.exe"), "dump", "badging", str(apk)], capture_output=True)
    metadata = result.stdout.decode("utf-8", errors="replace")
    packages = re.findall(r"(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", metadata)
    if (result.returncode or packages != [("cn.hongguo.tv", str(code), tv_version)]
            or re.search(r"(?m)^application-debuggable\b", metadata)):
        raise RuntimeError("APK 包名、版本或正式版标志不匹配")


def _unique_fields(pairs):
    fields = dict(pairs)
    if len(fields) != len(pairs):
        raise ValueError("duplicate field")
    return fields


def _verify_marker(archive):
    try:
        marker = archive.getinfo(DEVICE_MARKER)
        if not 0 < marker.file_size <= 4096:
            raise ValueError
        config = json.loads(archive.read(marker).decode('utf-8'), object_pairs_hook=_unique_fields)
        if (not isinstance(config, dict) or set(config) != {"registered", "source"}
                or config["registered"] is not False or config["source"] != "unregistered"):
            raise ValueError
    except (KeyError, ValueError, RecursionError):
        raise RuntimeError("APK 设备配置缺失或不是规定的未注册标记") from None


def _verify_libraries(archive):
    for abi, (elf_class, machine) in SUPPORTED_ABIS.items():
        libs = COMMON_LIBRARIES + (("libc++_shared.so",) if elf_class == 2 else ())
        for lib in libs:
            try:
                with archive.open(f"lib/{abi}/{lib}") as stream:
                    header = stream.read(64 if elf_class == 2 else 52)
                    if (len(header) != (64 if elf_class == 2 else 52)
                            or header[:7] != b'\x7fELF' + bytes((elf_class, 1, 1))
                            or header[16:20] != bytes((3, 0, machine, 0))):
                        raise ValueError
                    # Read through EOF for ZIP CRC verification without loading the library.
                    while stream.read(65536):
                        pass
            except (KeyError, ValueError):
                raise RuntimeError(f"APK 的 ARM{64 if elf_class == 2 else 32} 依赖缺失或架构不匹配") from None


def _verify_license_assets(archive):
    for member_name, source_path in LICENSE_ASSETS.items():
        try:
            expected = (ROOT / source_path).read_bytes()
        except OSError:
            raise RuntimeError("仓库根的许可或来源声明文件缺失：" + str(source_path)) from None
        if not expected:
            raise RuntimeError("仓库根的许可或来源声明文件为空：" + str(source_path))
        try:
            member = archive.getinfo(member_name)
        except KeyError:
            raise RuntimeError("APK 缺少许可或来源声明：" + member_name) from None
        if member.is_dir() or member.file_size <= 0:
            raise RuntimeError("APK 的许可或来源声明为空：" + member_name)
        packaged = archive.read(member)
        if hashlib.sha256(packaged).digest() != hashlib.sha256(expected).digest():
            raise RuntimeError("APK 的许可或来源声明摘要与仓库根不一致：" + member_name)


def verify_apk_contents(apk):
    """Read the release ZIP in place. Never extract or print its device configuration."""
    try:
        with zipfile.ZipFile(apk) as archive:
            names = set()
            for member in archive.infolist():
                name = member.orig_filename
                key = name.replace('\\', '/').casefold()
                if key in names or '\\' in name or '\x00' in name or any(
                        part in ('', '.', '..') for part in name.rstrip('/').split('/')):
                    raise RuntimeError("APK 存在重复或无效的 ZIP 条目")
                names.add(key)
            _verify_marker(archive)
            _verify_libraries(archive)
            _verify_license_assets(archive)
    except (zipfile.BadZipFile, OSError, EOFError, zlib.error, NotImplementedError):
        raise RuntimeError("无法核验 APK 归档") from None


def _approved_bytes(path, digest):
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != digest:
        raise RuntimeError("发布资产摘要与验收记录不符")
    return data


def verify_candidate(apk, sha256):
    if not apk or not re.fullmatch(r'[0-9a-fA-F]{64}', sha256 or ''):
        raise RuntimeError("请指定已验收的 --apk 和 --sha256")
    apk = Path(apk).resolve()
    tv_version, code = version()
    if not apk.is_file() or apk.name.lower() != f'hongguo-tv-{tv_version}.apk':
        raise RuntimeError("APK 缺失或文件名与版本不一致")
    _approved_bytes(apk, sha256.lower())
    verify_apk_contents(apk)
    verify_apk_metadata(apk, tv_version, code)
    verify_signature(apk)
    _approved_bytes(apk, sha256.lower())
    return apk, tv_version, code


def upload(release,path,secret,expected_digest,expected_names):
    data = _approved_bytes(path, expected_digest)
    require_draft(call("GET","/releases/"+str(release["id"]),secret), expected_names)
    digest="sha256:"+expected_digest
    current=call("GET","/releases/"+str(release["id"])+"/assets",secret)
    _reject_extra_assets(current, expected_names)
    old=next((asset for asset in current if asset["name"]==path.name),None)
    if old:
        if old.get("state") == "uploaded" and old.get("digest")==digest and old["size"]==len(data):return
        require_draft(call("GET","/releases/"+str(release["id"]),secret), expected_names)
        call("DELETE","/releases/assets/"+str(old["id"]),secret)
        require_draft(call("GET","/releases/"+str(release["id"]),secret), expected_names)
    url=release["upload_url"].split("{")[0]+"?name="+quote(path.name)
    status,asset=request("POST",url,secret,raw=data,content_type="application/octet-stream")
    if status!=201 or asset.get("size")!=len(data) or asset.get("digest") not in (None,digest):raise RuntimeError("上传资产校验失败")
    print("已上传：",path.name,asset["size"],"bytes",flush=True)

def preflight(source_commit, apk, sha256):
    """Run every local check before credential access, network calls or staging."""
    if not re.fullmatch(r"[a-f0-9]{40}", source_commit or ""):
        raise RuntimeError("源码提交格式不正确")
    if subprocess.check_output(["git", "--no-optional-locks", "status", "--porcelain",
                                "--untracked-files=all", "--ignore-submodules=none"], cwd=ROOT).strip():
        raise RuntimeError("源码仍有未提交改动，停止发布")
    current = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    if source_commit != current:
        raise RuntimeError("发布提交与当前源码不一致，停止发布")
    apk, tv_version, code = verify_candidate(apk, sha256)
    notes = current_release_notes(ROOT / "docs/release-notes.md", tv_version)
    return apk, tv_version, code, notes


def publish(source_commit, apk=None, sha256=None):
    apk, tv_version, code, notes = preflight(source_commit, apk, sha256)
    tag = "v" + tv_version
    digest = sha256.lower()
    staging = ROOT / "_work/release"
    staging.mkdir(parents=True, exist_ok=True)
    public_apk = staging / ("hongguo-tv-" + tv_version + ".APK")
    if public_apk.resolve() != apk:
        public_apk.write_bytes(_approved_bytes(apk, digest))
    manifest = feed(tv_version, code, public_apk, notes)
    if manifest["sha256"] != digest:
        raise RuntimeError("正式 APK 摘要与验收记录不符")
    latest = staging / "latest.json"
    sums = staging / "SHA256SUMS.txt"
    metadata = {latest: json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"),
                sums: f"{digest}  {public_apk.name}\n".encode("utf-8")}
    expected = {public_apk.name: digest}
    for path, data in metadata.items():
        path.write_bytes(data)
        expected[path.name] = hashlib.sha256(data).hexdigest()
    secret = token()
    remote=call("GET","/commits/"+source_commit,secret)
    if remote.get("sha")!=source_commit:raise RuntimeError("正式源码提交尚未推送")
    release = find_release(tag, secret)
    if release is None:
        release=call("POST","/releases",secret,data={"tag_name":tag,"target_commitish":source_commit,"name":"红果客厅 TV "+tv_version,"body":notes,"draft":True,"prerelease":False})
    require_draft(release, expected)
    ref_status,ref=request("GET",API+"/git/ref/tags/"+tag,secret)
    if ref_status==200 and resolve_tag_commit(ref,secret)!=source_commit:raise RuntimeError("该草稿已有不同源码标签，请检查后再发布")
    if ref_status not in (200, 404):
        raise RuntimeError("无法核对草稿源码标签 HTTP " + str(ref_status))
    for path in (public_apk, latest, sums):
        upload(release, path, secret, expected[path.name], expected)
    uploaded = call("GET", "/releases/"+str(release["id"]), secret)
    require_draft(uploaded)
    verified_assets(uploaded, (public_apk, latest, sums), expected)
    done=call("PATCH","/releases/"+str(release["id"]),secret,data={"draft":False,"make_latest":"true","target_commitish":source_commit,"body":notes,"name":"红果客厅 TV "+tv_version})
    if done.get("draft"):raise RuntimeError("发布未完成")
    print("已发布：",done["html_url"],flush=True)

def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="只做离线预检，不读取发布凭据或创建草稿")
    parser.add_argument("--source-commit", required=True, help="构建时的完整 Git 提交号")
    parser.add_argument("--apk", required=True, type=Path, help="已验收的 TV 安装包路径")
    parser.add_argument("--sha256", required=True, help="验收记录中的 APK SHA-256")
    args = parser.parse_args(argv)
    if args.check:
        preflight(args.source_commit, args.apk, args.sha256)
        print("TV 离线发布预检通过")
    else:
        publish(args.source_commit, args.apk, args.sha256)


if __name__ == "__main__":
    try:
        main()
    except Exception as e:
        print("发布停止：", str(e), file=sys.stderr)
        raise SystemExit(1)
