"""Verify a published TV build against its original acceptance record."""
import argparse
import hashlib
import json
from pathlib import Path

import publish

API = publish.API
REPOSITORY = 'https://github.com/' + publish.REPO


def read(url, secret=None):
    status, value = publish.request('GET', url, secret)
    if status != 200:
        raise RuntimeError('获取发布信息或下载资产失败，HTTP ' + str(status))
    return value


def document(url, secret=None):
    value = read(url, secret)
    if isinstance(value, bytes):
        try:
            value = json.loads(value)
        except ValueError:
            raise RuntimeError('发布信息或更新清单不是有效的 JSON') from None
    if not isinstance(value, dict):
        raise RuntimeError('发布信息或更新清单格式不正确')
    return value


def verify_tag(tag, source_commit, secret):
    ref = document(API + '/git/ref/tags/' + tag, secret)
    if publish.resolve_tag_commit(ref, secret) != source_commit:
        raise RuntimeError('发布标签与构建提交不一致')


def asset(release, base, name):
    assets = release.get('assets')
    if not isinstance(assets, list):
        raise RuntimeError('发布资产列表无效')
    matches = [item for item in assets if isinstance(item, dict) and item.get('name') == name]
    if (len(matches) != 1 or matches[0].get('state') != 'uploaded'
            or matches[0].get('browser_download_url') != base + name):
        raise RuntimeError('发布资产缺失、重复或地址不符：' + name)
    return matches[0]


def verified_asset(release, base, name, size, digest):
    remote = asset(release, base, name)
    if remote.get('size') != size or remote.get('digest') != 'sha256:' + digest:
        raise RuntimeError('公开资产大小或摘要与验收记录不符：' + name)
    return remote


def verified_text_asset(release, base, name, text):
    """Check the exact LF/CRLF outputs of the publisher, not arbitrary JSON whitespace."""
    remote = asset(release, base, name)
    for data in (text.encode('utf-8'), text.replace('\n', '\r\n').encode('utf-8')):
        if remote.get('size') == len(data) and remote.get('digest') == 'sha256:' + hashlib.sha256(data).hexdigest():
            return remote, data
    raise RuntimeError('公开资产大小或摘要与验收记录不符：' + name)


def download(remote, size, digest):
    data = read(remote['browser_download_url'])
    if not isinstance(data, bytes) or len(data) != size or hashlib.sha256(data).hexdigest() != digest:
        raise RuntimeError('下载的资产与验收记录不符：' + remote['name'])
    return data


def verify(apk, sha256, source_commit):
    local, version, code, notes = publish.preflight(source_commit, apk, sha256)
    digest = sha256.lower()
    size = local.stat().st_size
    name = f'hongguo-tv-{version}.APK'
    tag = 'v' + version
    base = REPOSITORY + '/releases/download/' + tag + '/'
    secret = publish.token()
    release = document(API + '/releases/latest', secret)
    if (release.get('tag_name') != tag or release.get('draft') is not False
            or release.get('prerelease') is not False):
        raise RuntimeError('当前公开版本与验收版本不一致')
    remote_assets = release.get('assets')
    if not isinstance(remote_assets, list) or any(not isinstance(item, dict)
            or not isinstance(item.get('name'), str) for item in remote_assets):
        raise RuntimeError('发布资产列表无效')
    publish._reject_extra_assets(remote_assets, {name, 'latest.json', 'SHA256SUMS.txt'})
    verify_tag(tag, source_commit, secret)
    binary = verified_asset(release, base, name, size, digest)
    # Reproduce feed()'s stable field order without opening a second same-name
    # file: the explicitly selected local path may use a lowercase .apk suffix.
    platform = {'version': version, 'versionCode': code, 'url': base + name, 'size': size,
                'sha256': digest, 'notes': notes, 'supportedAbis': list(publish.SUPPORTED_ABIS)}
    expected_feed = {'version': version, 'sha256': digest, 'notes': notes,
                     'repository': REPOSITORY, 'platforms': {'android-tv': platform}}
    feed_text = json.dumps(expected_feed, ensure_ascii=False, indent=2)
    feed_asset, _ = verified_text_asset(release, base, 'latest.json', feed_text)
    feed = document(feed_asset['browser_download_url'])
    if (feed.get('version') != version or feed.get('sha256') != digest or feed.get('notes') != notes
            or feed.get('platforms') != {'android-tv': platform} or feed.get('repository') != REPOSITORY):
        raise RuntimeError('TV 更新清单与验收版本不一致')
    sums_asset, sums = verified_text_asset(release, base, 'SHA256SUMS.txt', digest + '  ' + name + '\n')
    sums_digest = hashlib.sha256(sums).hexdigest()
    if download(sums_asset, len(sums), sums_digest) != sums:
        raise RuntimeError('公开校验清单与验收记录不符')
    download(binary, size, digest)
    return {'repository': publish.REPO, 'tag': tag, 'version': version, 'sourceCommit': source_commit,
            'versionCode': code, 'size': size, 'sha256': digest, 'independentUpdateFeed': True,
            'checksumsVerified': True, 'deliveryAssetsVerified': 1}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--sha256', required=True)
    parser.add_argument('--source-commit', required=True)
    args = parser.parse_args(argv)
    print(json.dumps(verify(args.apk, args.sha256, args.source_commit), ensure_ascii=False))


if __name__ == '__main__':
    try:
        main()
    except RuntimeError as error:
        raise SystemExit(str(error)) from None
