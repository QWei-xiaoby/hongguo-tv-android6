"""Offline tests for validating an explicitly selected TV release."""
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools'))
import github
import publish


class VerifyReleaseTests(unittest.TestCase):
    commit = 'a' * 40
    version = '1.1.3'
    api = publish.API
    repo = 'https://github.com/' + publish.REPO

    def mock(self, obj, name, *args, **kwargs):
        change = patch.object(obj, name, *args, **kwargs)
        self.addCleanup(change.stop)
        return change.start()

    def setUp(self):
        self.auth = self.mock(publish, 'token', side_effect=AssertionError('credential access on import'))
        self.http = self.mock(publish, 'request', side_effect=AssertionError('HTTP on import'))
        self.mock(github, 'token', self.auth)
        self.mock(github, 'request', self.http)
        self.signature = self.mock(publish, 'verify_signature')
        self.metadata = self.mock(publish, 'verify_apk_metadata')
        self.inspect = self.mock(publish, 'verify_apk_contents')
        spec = importlib.util.spec_from_file_location('tv_verifier', ROOT / 'tools/verify-release.py')
        self.verifier = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(self.verifier)
        self.auth.assert_not_called()
        self.http.assert_not_called()
        self.signature.assert_not_called()
        self.auth.side_effect = None
        self.auth.return_value = 'fixture'
        self.http.side_effect = self.respond
        (ROOT / '_work').mkdir(exist_ok=True)
        work = tempfile.TemporaryDirectory(dir=ROOT / '_work')
        self.addCleanup(work.cleanup)
        root = Path(work.name)
        self.mock(publish, 'ROOT', root)
        self.mock(publish, 'version', return_value=(self.version, 14))
        self.git = self.mock(publish.subprocess, 'check_output', side_effect=[b'', self.commit])
        self.data = b'approved TV package'
        self.digest = hashlib.sha256(self.data).hexdigest()
        name = 'hongguo-tv-1.1.3.APK'
        self.apk = root / 'isolated' / name
        self.apk.parent.mkdir()
        self.apk.write_bytes(self.data)
        self.old = root / 'app/build/outputs/apk/release' / name.lower()
        self.old.parent.mkdir(parents=True)
        self.old.write_bytes(b'x' * len(self.data))
        (root / 'docs').mkdir()
        notes = '红果客厅 TV 1.1.3 · 测试\n'
        (root / 'docs/release-notes.md').write_text(notes, encoding='utf-8')
        self.args = ['--apk', str(self.apk), '--sha256', self.digest.upper(), '--source-commit', self.commit]
        base = self.repo + '/releases/download/v1.1.3/'
        self.download = base + name
        self.feed_url = base + 'latest.json'
        self.asset = {'name': name, 'state': 'uploaded', 'size': len(self.data),
                      'digest': 'sha256:' + self.digest, 'browser_download_url': self.download}
        self.release = {'tag_name': 'v1.1.3', 'draft': False, 'prerelease': False,
                        'assets': [self.asset, {'name': 'latest.json', 'state': 'uploaded',
                                                'browser_download_url': self.feed_url}]}
        self.feed = publish.feed(self.version, 14, self.apk, notes)
        self.platform = self.feed['platforms']['android-tv']
        self.ref = self.api + '/git/ref/tags/v1.1.3'
        self.responses = {self.api + '/releases/latest': self.release,
                          self.ref: {'object': {'type': 'commit', 'sha': self.commit}},
                          self.feed_url: self.feed, self.download: self.data}
        self.sums_url = base + 'SHA256SUMS.txt'
        self.sums = (self.digest + '  ' + name + '\n').encode('utf-8')
        feed_bytes = json.dumps(self.feed, ensure_ascii=False, indent=2).encode('utf-8')
        self.release['assets'] = [self.asset]
        for asset_name, data, url in (('latest.json', feed_bytes, self.feed_url),
                                      ('SHA256SUMS.txt', self.sums, self.sums_url)):
            self.release['assets'].append({'name': asset_name, 'state': 'uploaded', 'size': len(data),
                                          'digest': 'sha256:' + hashlib.sha256(data).hexdigest(),
                                          'browser_download_url': url})
        self.responses[self.sums_url] = self.sums

    def respond(self, method, url, secret=None):
        self.assertEqual(method, 'GET')
        self.assertEqual(secret, 'fixture' if url.startswith(self.api + '/') else None)
        return 200, self.responses[url]

    def test_cli_uses_explicit_apk_even_when_gradle_path_has_same_name_and_size(self):
        with patch('sys.stdout', new_callable=io.StringIO) as output:
            self.verifier.main(self.args)
        result = json.loads(output.getvalue())
        self.inspect.assert_called_once_with(self.apk)
        self.metadata.assert_called_once_with(self.apk, self.version, 14)
        self.signature.assert_called_once_with(self.apk)
        self.assertEqual(result['sourceCommit'], self.commit)
        self.assertEqual(result['sha256'], self.digest)
        self.assertTrue(result['independentUpdateFeed'])
        self.assertEqual({request.args[1] for request in self.http.call_args_list}, set(self.responses))

    def test_annotated_tag_json_bytes_and_lowercase_local_apk(self):
        self.responses[self.api + '/git/tags/' + 'b' * 40] = self.responses[self.ref]
        self.responses[self.ref] = {'object': {'type': 'tag', 'sha': 'b' * 40}}
        self.responses[self.feed_url] = json.dumps(self.feed).encode()
        self.old.write_bytes(self.data)
        self.verifier.verify(self.old, self.digest, self.commit)

    def test_missing_arguments_never_read_credentials(self):
        with patch('sys.stderr', new_callable=io.StringIO), self.assertRaises(SystemExit):
            self.verifier.main([])
        self.auth.assert_not_called()
        self.http.assert_not_called()

    def test_same_filename_wrong_bytes_fail_locally(self):
        with self.assertRaisesRegex(RuntimeError, '摘要'):
            self.verifier.verify(self.old, self.digest, self.commit)
        self.auth.assert_not_called()
        self.http.assert_not_called()

    def test_wrong_local_commit_stops_before_auth(self):
        with self.assertRaisesRegex(RuntimeError, '源码'):
            self.verifier.verify(self.apk, self.digest, 'b' * 40)
        self.auth.assert_not_called()
        self.http.assert_not_called()

    def test_release_tag_asset_and_feed_must_match(self):
        for field, changes in ((self.release, {'tag_name': 'v1.0.0'}), (self.release, {'draft': True}),
                               (self.release, {'prerelease': True}),
                               (self.responses[self.ref]['object'], {'sha': 'c' * 40}),
                               (self.asset, {'digest': 'sha256:' + '0' * 64}),
                               (self.asset, {'browser_download_url': 'https://example.invalid/old.APK'}),
                               (self.release, {'assets': self.release['assets'] + [self.asset]}),
                               (self.feed, {'version': '1.0.0'}), (self.feed, {'sha256': '0' * 64}),
                               (self.platform, {'size': 2}), (self.platform, {'url': 'wrong'}),
                               (self.platform, {'sha256': '0' * 64}), (self.platform, {'version': '1.0.0'}),
                               (self.platform, {'versionCode': 15}), (self.feed, {'repository': 'wrong'}),
                               (self.responses, {self.download: self.old.read_bytes()})):
            self.git.side_effect = [b'', self.commit]
            with self.subTest(field=list(changes)), patch.dict(field, changes), self.assertRaises(RuntimeError):
                self.verifier.verify(self.apk, self.digest, self.commit)

    def test_published_extra_deliverables_are_rejected_before_downloads(self):
        self.release['assets'].append({'name': 'old-package.APK'})
        with self.assertRaisesRegex(RuntimeError, '额外'):
            self.verifier.verify(self.apk, self.digest, self.commit)
        self.assertFalse(any(call.args[1] in (self.download, self.feed_url, self.sums_url)
                             for call in self.http.call_args_list))

    def test_unrelated_documentation_is_allowed(self):
        self.release['assets'].append({'name': 'manual.txt'})
        self.verifier.verify(self.apk, self.digest, self.commit)

    def test_checksum_asset_is_required_and_checked_byte_for_byte(self):
        with patch.dict(self.responses, {self.sums_url: b'wrong checksum'}), self.assertRaises(RuntimeError):
            self.verifier.verify(self.apk, self.digest, self.commit)
        self.git.side_effect = [b'', self.commit]
        self.release['assets'] = [item for item in self.release['assets'] if item['name'] != 'SHA256SUMS.txt']
        with self.assertRaisesRegex(RuntimeError, '缺失'):
            self.verifier.verify(self.apk, self.digest, self.commit)

    def test_feed_asset_size_and_digest_are_verified(self):
        remote = next(item for item in self.release['assets'] if item['name'] == 'latest.json')
        for changes in ({'size': 1}, {'digest': 'sha256:' + '0' * 64}):
            self.git.side_effect = [b'', self.commit]
            with patch.dict(remote, changes), self.assertRaisesRegex(RuntimeError, '摘要'):
                self.verifier.verify(self.apk, self.digest, self.commit)

    def test_windows_publisher_crlf_metadata_is_verified_exactly(self):
        feed_bytes = json.dumps(self.feed, ensure_ascii=False, indent=2).replace('\n', '\r\n').encode('utf-8')
        self.sums = (self.digest + '  ' + self.apk.name + '\r\n').encode('utf-8')
        for name, data in (('latest.json', feed_bytes), ('SHA256SUMS.txt', self.sums)):
            remote = next(item for item in self.release['assets'] if item['name'] == name)
            remote.update(size=len(data), digest='sha256:' + hashlib.sha256(data).hexdigest())
        self.responses[self.sums_url] = self.sums
        result = self.verifier.verify(self.apk, self.digest, self.commit)
        self.assertTrue(result['checksumsVerified'])

    def test_metadata_variants_do_not_accept_arbitrary_whitespace(self):
        remote = next(item for item in self.release['assets'] if item['name'] == 'latest.json')
        invalid = json.dumps(self.feed, ensure_ascii=False, indent=2).replace('\n', '\r', 1).encode('utf-8')
        remote.update(size=len(invalid), digest='sha256:' + hashlib.sha256(invalid).hexdigest())
        with self.assertRaisesRegex(RuntimeError, '摘要'):
            self.verifier.verify(self.apk, self.digest, self.commit)


if __name__ == '__main__':
    unittest.main()
