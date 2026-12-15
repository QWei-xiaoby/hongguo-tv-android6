import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile
ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"tools"))
import publish

class PublishTest(unittest.TestCase):
    def test_metadata_requires_exact_package_code_version_and_release_variant(self):
        valid = b"package: name='cn.hongguo.tv' versionCode='14' versionName='1.1.3'\r\n"
        with patch.object(publish, '_build_tool', return_value='aapt.exe'), \
             patch.object(publish.subprocess, 'run') as sdk:
            sdk.return_value.returncode = 0
            sdk.return_value.stdout = valid
            publish.verify_apk_metadata(Path('test.apk'), '1.1.3', 14)
            for bad in (valid.replace(b'.tv', b'.tv.qa'), valid.replace(b'14', b'15'),
                        valid.replace(b'1.1.3', b'1.1.4'), valid + b'application-debuggable\r\n',
                        valid + valid, b''):
                sdk.return_value.stdout = bad
                with self.subTest(bad=bad), self.assertRaisesRegex(RuntimeError, '包名'):
                    publish.verify_apk_metadata(Path('test.apk'), '1.1.3', 14)
            sdk.return_value.returncode = 1
            sdk.return_value.stdout = valid
            with self.assertRaisesRegex(RuntimeError, '包名'):
                publish.verify_apk_metadata(Path('test.apk'), '1.1.3', 14)

    def test_tv_feed_is_independent_and_can_bootstrap_without_pc(self):
        (ROOT/"_work").mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=ROOT/"_work") as name:
            apk=Path(name)/"hongguo-tv-1.1.3.APK";apk.write_bytes(b"signed-test-placeholder")
            result=publish.feed("1.1.3",14,apk,"TV notes")
        self.assertEqual(result["version"],"1.1.3")
        self.assertEqual(set(result["platforms"]),{"android-tv"})
        tv=result["platforms"]["android-tv"]
        self.assertEqual(tv["versionCode"],14)
        self.assertEqual(tv["size"],len(b"signed-test-placeholder"))
        self.assertEqual(tv["sha256"],result["sha256"])
        self.assertEqual(tv["url"],"https://github.com/dddmiku/hongguo-tv/releases/download/v1.1.3/hongguo-tv-1.1.3.APK")
    def test_release_notes_select_only_the_current_version(self):
        """The published body must describe this build, not the whole history."""
        from pathlib import Path
        import tempfile
        (ROOT / "_work").mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=ROOT / "_work") as folder:
            path = Path(folder) / "release-notes.md"
            path.write_text(
                "红果客厅 TV 1.3.9 · 2026-11-26 · 当前（ARM64）\n\n- 本版内容\n\n"
                "红果客厅 TV 1.3.8 · 2026-11-26 · 旧版（ARM64）\n\n- 旧版内容\n", encoding="utf-8")
            notes = publish.current_release_notes(path, "1.3.9")
            self.assertIn("本版内容", notes)
            self.assertNotIn("旧版内容", notes)
            self.assertNotIn("1.3.8", notes)
            with self.assertRaises(RuntimeError):
                publish.current_release_notes(path, "1.3.7")
    def test_public_assets_are_immutable(self):
        with self.assertRaisesRegex(RuntimeError,"已公开"):publish.require_draft({"draft":False})
        publish.require_draft({"draft":True})

    def test_interrupted_draft_is_found_when_tag_lookup_returns_404(self):
        draft = {"id": 101, "tag_name": "v1.3.4", "draft": True}
        with patch.object(publish, "request", side_effect=[(404, {}), (200, [draft])]) as request:
            self.assertEqual(publish.find_release("v1.3.4", "fixture"), draft)
        self.assertEqual(request.call_count, 2)

    def test_draft_asset_requires_digest_and_uploaded_state(self):
        (ROOT / "_work").mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=ROOT / "_work") as directory:
            asset = Path(directory) / "latest.json"
            data = b'{"version":"1.3.4"}'
            asset.write_bytes(data)
            uploaded = {"name": asset.name, "size": len(data), "state": "uploaded",
                        "digest": "sha256:" + hashlib.sha256(data).hexdigest()}
            with self.assertRaisesRegex(RuntimeError, "完整校验"):
                publish.verified_assets({"assets": [{**uploaded, "digest": None}]}, [asset])
            publish.verified_assets({"assets": [uploaded]}, [asset])

    def test_dirty_source_stops_publish_before_credentials_are_loaded(self):
        with patch.object(publish.subprocess, "check_output", return_value=b" M app/build.gradle"):
            with patch.object(publish, "token") as credentials:
                with self.assertRaisesRegex(RuntimeError, "未提交"):
                    publish.publish("a" * 40)
        credentials.assert_not_called()
    def test_invalid_version_and_filename_cannot_publish(self):
        with self.assertRaises(ValueError):publish.feed("1.1.3",14,Path("wrong.APK"),"")
        with self.assertRaises(ValueError):publish.feed("bad",14,Path("unused.APK"),"")
        with self.assertRaises(ValueError):publish.feed("1.1.3",True,Path("unused.APK"),"")
    def test_app_and_publisher_use_only_new_tv_repository(self):
        source=(ROOT/"app/src/main/java/cn/hongguo/tv/update/Updater.java").read_text(encoding="utf-8")
        self.assertIn('REPO = "dddmiku/hongguo-tv"',source)
        self.assertNotIn("hongguo-desktop-releases",source)
        self.assertEqual(publish.REPO,"dddmiku/hongguo-tv")

class LocalReleaseTest(unittest.TestCase):
    """Exercise the publishing contract with local ZIP files and mocks."""
    marker = b'{"registered":false,"source":"unregistered"}'
    marker_path = 'assets/device.json'
    abis = ('arm64-v8a', 'armeabi-v7a')
    commit = 'a' * 40

    def setUp(self):
        (ROOT / '_work').mkdir(exist_ok=True)
        work = tempfile.TemporaryDirectory(dir=ROOT / '_work')
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.apk = self.root / 'hongguo-tv-1.1.3.APK'
        self.notice_bytes = (ROOT / 'THIRD_PARTY_NOTICES.md').read_bytes()
        self.gpl_bytes = (ROOT / 'LICENSES/GPL-3.0-only.txt').read_bytes()
        self.members = {
            self.marker_path: self.marker,
            'assets/licenses/THIRD_PARTY_NOTICES.txt': self.notice_bytes,
            'assets/licenses/GPL-3.0-only.txt': self.gpl_bytes,
        }
        for abi, bits, machine in zip(self.abis, (2, 1), (183, 40)):
            header = b'\x7fELF' + bytes((bits, 1, 1)) + bytes(9) + bytes((3, 0, machine, 0)) + bytes(44)
            for lib in ('libhongguo_signer.so', 'libhongguo_jnidispatch.so', 'libEncryptor.so'):
                self.members[f'lib/{abi}/{lib}'] = header
            if bits == 2:
                self.members[f'lib/{abi}/libc++_shared.so'] = header
        (self.root / 'docs').mkdir()
        (self.root / 'docs/release-notes.md').write_text('红果客厅 TV 1.1.3 · 测试\n', encoding='utf-8')
        (self.root / 'THIRD_PARTY_NOTICES.md').write_bytes(self.notice_bytes)
        (self.root / 'LICENSES').mkdir()
        (self.root / 'LICENSES/GPL-3.0-only.txt').write_bytes(self.gpl_bytes)
        self.mock(publish, 'ROOT', self.root)
        self.mock(publish, 'version', return_value=('1.1.3', 14))
        self.auth = self.mock(publish, 'token', side_effect=AssertionError('unexpected credential read'))
        self.http = self.mock(publish, 'request', side_effect=AssertionError('unexpected network access'))
        self.git = self.mock(publish.subprocess, 'check_output', side_effect=lambda args, **kw:
                             self.commit if 'rev-parse' in args else b'')
        self.signature = self.mock(publish, 'verify_signature')
        self.metadata = self.mock(publish, 'verify_apk_metadata')
        self.pack()

    def mock(self, obj, name, *args, **kwargs):
        changes = patch.object(obj, name, *args, **kwargs)
        self.addCleanup(changes.stop)
        return changes.start()

    def pack(self, members=None, duplicate=None):
        contents = self.members if members is None else members
        with zipfile.ZipFile(self.apk, 'w') as z:
            for name, raw in contents.items():
                z.writestr(name, raw)
            if duplicate:
                with warnings.catch_warnings():
                    warnings.simplefilter('ignore', UserWarning)
                    z.writestr(duplicate, contents[duplicate])
        self.sha = hashlib.sha256(self.apk.read_bytes()).hexdigest()

    def rejected(self, message):
        with self.assertRaisesRegex(RuntimeError, message) as caught:
            publish.publish(self.commit, self.apk, self.sha)
        self.assertNotIn('private-fixture', str(caught.exception))
        self.auth.assert_not_called()
        self.http.assert_not_called()
        self.assertFalse((self.root / '_work/release').exists())

    def test_check_is_offline_and_reads_only_explicit_candidate(self):
        old = self.root / 'app/build/outputs/apk/release/hongguo-tv-1.1.3.apk'
        old.parent.mkdir(parents=True)
        old.write_bytes(b'old file')
        with patch('builtins.print'):
            publish.main(['--check', '--apk', str(self.apk), '--sha256', self.sha.upper(),
                          '--source-commit', self.commit])
        self.signature.assert_called_once_with(self.apk)
        self.metadata.assert_called_once()
        self.auth.assert_not_called()
        self.http.assert_not_called()
        self.assertFalse((self.root / '_work/release').exists())

    def test_strict_marker_rejects_unknown_fields_duplicate_keys_invalid_json_and_false_lookalikes(self):
        for index, raw in enumerate((b'{}', b'[]', b'null', b'{', b'\xff', b' ' * 5000,
                 b'{"registered":false}', b'{"registered":false,"source":"private-fixture"}',
                 b'{"registered":0,"source":"unregistered"}', b'{"registered":true,"source":"unregistered"}',
                 b'{"registered":false,"source":"unregistered","private-fixture":null}',
                 b'{"registered":true,"registered":false,"source":"unregistered"}',
                 b'{"registered":false,"source":"private-fixture","source":"unregistered"}')):
            with self.subTest(index=index):
                self.pack({**self.members, self.marker_path: raw})
                self.rejected('设备配置')
        self.pack({k: v for k, v in self.members.items() if k != self.marker_path})
        self.rejected('设备配置')

    def test_duplicate_zip_entries_and_corrupt_archives_are_rejected(self):
        for name in (self.marker_path, f'lib/{self.abis[0]}/libEncryptor.so',
                     'assets/licenses/GPL-3.0-only.txt'):
            self.pack(duplicate=name)
            self.rejected('重复')
        self.pack({**self.members, self.marker_path.upper(): self.marker})
        self.rejected('重复')
        self.apk.write_bytes(b'not a zip')
        self.sha = hashlib.sha256(self.apk.read_bytes()).hexdigest()
        self.rejected('归档')

    def test_missing_or_empty_dependency_on_each_abi_is_rejected(self):
        for name in self.members:
            if not name.startswith('lib/'):
                continue
            with self.subTest(name=name):
                self.pack({k: v for k, v in self.members.items() if k != name})
                self.rejected('依赖')
                self.pack({**self.members, name: b''})
                self.rejected('依赖')

    def test_copying_a_library_into_wrong_architecture_fails(self):
        other, target = (f'lib/{abi}/libEncryptor.so' for abi in self.abis)
        self.pack({**self.members, target: self.members[other]})
        self.rejected('依赖')

    def test_missing_empty_or_mismatched_license_assets_are_rejected(self):
        for name in publish.LICENSE_ASSETS:
            with self.subTest(case='missing', name=name):
                self.pack({k: v for k, v in self.members.items() if k != name})
                self.rejected('许可')
            with self.subTest(case='empty', name=name):
                self.pack({**self.members, name: b''})
                self.rejected('许可')
            with self.subTest(case='digest', name=name):
                self.pack({**self.members, name: b'X' * len(self.members[name])})
                self.rejected('摘要')

    def test_apk_license_assets_must_match_repository_root_copies(self):
        (self.root / 'THIRD_PARTY_NOTICES.md').write_bytes(self.notice_bytes + b'changed')
        self.rejected('摘要')

    def test_digest_filename_source_and_signature_are_checked_before_credentials(self):
        for apk, digest, commit in ((None, self.sha, self.commit), (self.apk, None, self.commit),
                (self.apk, '0' * 64, self.commit), (self.apk, self.sha, 'main'),
                (self.apk, self.sha, 'b' * 40), (self.root / 'wrong.APK', self.sha, self.commit)):
            with self.assertRaises(RuntimeError):
                publish.publish(commit, apk, digest)
        self.signature.side_effect = RuntimeError('签名不匹配')
        self.rejected('签名')

    def test_candidate_replacement_during_inspection_is_rejected(self):
        self.signature.side_effect = lambda path: path.write_bytes(b'x' * path.stat().st_size)
        self.rejected('摘要')

    def test_payload_changed_after_inspection_is_never_uploaded(self):
        self.apk.write_bytes(b'x' * self.apk.stat().st_size)
        with self.assertRaisesRegex(RuntimeError, '摘要'):
            publish.upload({'id': 42}, self.apk, 'fixture', self.sha, {self.apk.name})
        self.http.assert_not_called()

    def test_preflight_errors_stop_both_cli_paths_before_staging(self):
        args = ['--apk', str(self.apk), '--sha256', self.sha, '--source-commit', self.commit]
        self.metadata.side_effect = RuntimeError('包名错误')
        for mode in ([], ['--check']):
            with self.subTest(mode=mode), self.assertRaisesRegex(RuntimeError, '包名'):
                publish.main(mode + args)
        self.auth.assert_not_called()
        self.http.assert_not_called()
        self.signature.assert_not_called()
        self.assertFalse((self.root / '_work/release').exists())

    def test_stale_draft_deliverables_block_before_upload_or_replacement(self):
        self.auth.side_effect = None
        self.auth.return_value = 'fixture'
        for name in ('old.EXE', 'old.APK', 'old.msi', 'other.zip', 'build.TAR.GZ', 'old.7z',
                     'old.exe.blockmap', 'latest-old.json', 'latest.yml', 'updates.YAML',
                     'legacy-SHA256SUMS.txt', 'old.apk.sha512', 'checksums.txt'):
            with self.subTest(name=name):
                self.http.reset_mock()
                draft = {'id': 42, 'tag_name': 'v1.1.3', 'draft': True,
                         'assets': [{'id': 11, 'name': self.apk.name}, {'id': 12, 'name': name}]}
                self.http.side_effect = [(200, {'sha': self.commit}), (200, draft), (404, {}),
                                         (200, draft), (200, draft['assets'])]
                with self.assertRaisesRegex(RuntimeError, '额外'):
                    publish.publish(self.commit, self.apk, self.sha)
                self.assertTrue(all(call.args[0] == 'GET' for call in self.http.call_args_list))

    def test_stale_draft_deliverable_added_after_upload_blocks_publication(self):
        self.auth.side_effect = None
        self.auth.return_value = 'fixture'
        draft = {'id': 42, 'tag_name': 'v1.1.3', 'draft': True, 'assets': []}
        self.http.side_effect = [(200, {'sha': self.commit}), (200, draft), (404, {}), (200, draft)]

        def upload(release, path, secret, digest, expected_names):
            self.assertIn(path.name, expected_names)
            release['assets'].append({'name': path.name, 'size': path.stat().st_size,
                                      'state': 'uploaded', 'digest': 'sha256:' + digest})
            if path.name == 'SHA256SUMS.txt':
                release['assets'].append({'name': 'legacy-latest.json'})

        with patch.object(publish, 'upload', side_effect=upload), self.assertRaisesRegex(RuntimeError, '额外'):
            publish.publish(self.commit, self.apk, self.sha)
        self.assertTrue(all(call.args[0] == 'GET' for call in self.http.call_args_list))

    def test_mock_release_uses_approved_bytes_and_consistent_metadata(self):
        self.auth.side_effect = None
        self.auth.return_value = 'fixture'
        manual = {'id': 12, 'name': 'manual.txt'}
        draft = {'id': 42, 'tag_name': 'v1.1.3', 'draft': True, 'assets': [manual],
                 'upload_url': 'https://uploads.example/42{?name}'}
        uploaded = {}

        def respond(method, url, secret, **kw):
            self.assertEqual(secret, 'fixture')
            if method == 'GET':
                if url.endswith('/commits/' + self.commit):
                    return 200, {'sha': self.commit}
                if url.endswith('/releases/tags/v1.1.3') or url.endswith('/releases/42'):
                    return 200, draft
                if url.endswith('/git/ref/tags/v1.1.3'):
                    return 404, {}
                if url.endswith('/releases/42/assets'):
                    return 200, draft['assets']
            if method == 'POST' and url.startswith('https://uploads.example/42?name='):
                name = url.split('?name=')[1]
                self.assertNotIn(name, uploaded)
                uploaded[name] = data = kw['raw']
                asset = {'name': name, 'state': 'uploaded', 'size': len(data),
                         'digest': 'sha256:' + hashlib.sha256(data).hexdigest()}
                draft['assets'].append(asset)
                return 201, asset
            if method == 'PATCH' and url.endswith('/releases/42'):
                self.assertEqual(set(uploaded), {self.apk.name, 'latest.json', 'SHA256SUMS.txt'})
                self.assertIs(kw['data']['draft'], False)
                self.assertEqual(kw['data']['target_commitish'], self.commit)
                return 200, {'draft': False, 'html_url': 'https://example.invalid/42'}
            raise AssertionError('unexpected GitHub operation')

        self.http.side_effect = respond
        with patch('builtins.print'):
            publish.publish(self.commit, self.apk, self.sha.upper())
        self.assertEqual(self.http.call_args.args[0], 'PATCH')
        self.assertIn(manual, draft['assets'])
        self.assertEqual(uploaded[self.apk.name], self.apk.read_bytes())
        tv = json.loads(uploaded['latest.json'])['platforms']['android-tv']
        self.assertEqual(tv['sha256'], self.sha)
        self.assertEqual(tv['supportedAbis'], list(self.abis))
        self.assertEqual(uploaded['SHA256SUMS.txt'].decode(), f'{self.sha}  {self.apk.name}\n')

    def test_correct_annotated_draft_tag_is_preserved(self):
        self.auth.side_effect = None
        self.auth.return_value = 'fixture'
        annotation = 'b' * 40
        draft = {'id': 42, 'tag_name': 'v1.1.3', 'draft': True, 'assets': [],
                 'upload_url': 'https://uploads.example/42{?name}'}

        def respond(method, url, secret, **kwargs):
            self.assertEqual(method, 'GET' if '/git/' in url or '/commits/' in url else method)
            if method == 'GET' and url.endswith('/commits/' + self.commit):
                return 200, {'sha': self.commit}
            if method == 'GET' and url.endswith('/git/ref/tags/v1.1.3'):
                return 200, {'object': {'type': 'tag', 'sha': annotation}}
            if method == 'GET' and url.endswith('/git/tags/' + annotation):
                return 200, {'object': {'type': 'commit', 'sha': self.commit}}
            if method == 'GET' and (url.endswith('/releases/tags/v1.1.3') or url.endswith('/releases/42')):
                return 200, draft
            if method == 'PATCH' and url.endswith('/releases/42'):
                return 200, {'draft': False, 'html_url': 'https://example.invalid/release'}
            raise AssertionError('unexpected GitHub operation')

        def upload(release, path, secret, digest, expected):
            draft['assets'].append({'name': path.name, 'state': 'uploaded',
                                    'size': path.stat().st_size, 'digest': 'sha256:' + digest})

        self.http.side_effect = respond
        with patch.object(publish, 'upload', side_effect=upload), patch('builtins.print'):
            publish.publish(self.commit, self.apk, self.sha)
        self.assertFalse(any(call.args[0] == 'PATCH' and '/git/' in call.args[1]
                             for call in self.http.call_args_list))


if __name__=="__main__":unittest.main()
