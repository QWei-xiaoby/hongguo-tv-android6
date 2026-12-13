"""Parser and source-contract fixtures. No APK, SDK, report or device access."""
import importlib.util
import io
import json
import os
from pathlib import Path
import re
import subprocess
import unittest
from unittest.mock import patch


spec = importlib.util.spec_from_file_location('offline_ui', Path(__file__).with_name('verify-offline-ui.py'))
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
SUITES = ('ui.AccountQrUi', 'ui.PlayerControls', 'ui.PlayerSeason')
METHODS = ('testFirst', 'testSecond')
HIDDEN = 'private-fixture-output'


def record(cls, name, code):
    return (f'INSTRUMENTATION_STATUS: class={cls}\r\nINSTRUMENTATION_STATUS: test={name}\r\n'
            f'INSTRUMENTATION_STATUS_CODE: {code}\r\n')


def success(cls):
    return (''.join(record(cls, method, 1) + record(cls, method, 0) for method in METHODS)
            + 'INSTRUMENTATION_RESULT: stream=\r\nTime: 0.5\r\n\r\nOK (2 tests)\r\nINSTRUMENTATION_CODE: -1\r\n')


def geometry_progress():
    return ('INSTRUMENTATION_STATUS: rankGridProbe=viewport-v1\r\n'
            'INSTRUMENTATION_STATUS: displayPixels=1280x720\r\n'
            'INSTRUMENTATION_STATUS: density=1.0\r\n'
            'INSTRUMENTATION_STATUS: fontScale=1.0\r\n'
            'INSTRUMENTATION_STATUS: viewportPixels=1200x600\r\n'
            'INSTRUMENTATION_STATUS: gridPixels=1200x2000\r\n'
            'INSTRUMENTATION_STATUS: firstTwelveCardGeometry=0:0,0,400,100/400,100\r\n'
            'INSTRUMENTATION_STATUS_CODE: 2\r\n')


class PlayerControlsFixtureContractTests(unittest.TestCase):
    def test_timer_fixture_uses_bounded_state_checks_not_global_idle(self):
        # A source-level guard, not a claim that the historical emulator timeout is reproduced.
        source = (ui.ROOT / 'app/src/androidTest/java/cn/hongguo/tv/ui/PlayerControlsDeviceTest.java').read_text('utf-8')
        self.assertIsNone(re.search(r'\bwaitForIdleSync\s*\(', source),
                          'Control timers must not wait for unrelated global queue idleness')
        self.assertIsNone(re.search(r'\brunOnMainSync\s*\(', source),
                          'Control fixture main callbacks must have an explicit time bound')
        self.assertIsNotNone(re.search(r'completed\.await\([^\n]*TimeUnit\.SECONDS\)', source),
                             'Control fixture must bound the posted main callback')
        self.assertFalse('BusyMainQueue' in source, 'Do not add an artificial infinite busy-loop')


class OfflineUiTests(unittest.TestCase):
    def setUp(self):
        self.calls = []
        self.stops = []
        self.reports = []
        self.console = io.StringIO()
        self.instrument = lambda cls: (0, success(cls))
        self.target = 'test-target'
        self.ready = True
        self.match = True
        self.runner_match = True
        self.cleanup_code = 0
        self.digests = {ui.PACKAGE: 'a' * 64, ui.PACKAGE + '.test': 'b' * 64}
        self.args = [part for suite in SUITES for part in ('--suite', suite)]
        for mock in (patch.object(ui.subprocess, 'run', side_effect=self.command),
                     patch.object(ui, 'mumu', side_effect=lambda _: self.target),
                     patch.object(ui, 'check_apk', side_effect=lambda tool, path, pkg: self.digests[pkg]),
                     patch.object(Path, 'glob', side_effect=lambda pattern: iter([Path('33/aapt.exe')]
                                  if pattern == '*/aapt.exe' else [Path('example-qa-debug.apk')])),
                     patch.object(Path, 'read_text', return_value='public void testFirst() {} public void testSecond() {}'),
                     patch.object(Path, 'write_text', side_effect=lambda data, **kw: self.reports.append(json.loads(data))),
                     patch.dict(os.environ, {'ProgramFiles': 'fixture', 'LOCALAPPDATA': 'fixture'}),
                     patch('sys.stdout', self.console)):
            mock.start()
            self.addCleanup(mock.stop)

    def command(self, args, **kwargs):
        self.assertEqual(args[1:3], ('-s', 'test-target'))
        parts = args[3:]
        code = 0
        if parts == ('get-state',):
            out = 'device' if self.ready else 'offline'
        elif parts == ('shell', 'getprop', 'sys.boot_completed'):
            out = '1'
        elif parts[:3] == ('shell', 'pm', 'path'):
            self.assertIn(parts[3], self.digests)
            out = f'package:/data/app/{parts[3]}/base.apk'
        elif parts[:2] == ('shell', 'sha256sum'):
            digest = self.digests[parts[2].split('/')[-2]]
            out = (digest if self.match else '0' * 64) + '  ' + parts[2]
        elif parts == ('shell', 'pm', 'list', 'instrumentation', ui.PACKAGE):
            out = ('instrumentation:' + ui.PACKAGE + '.test/' + ui.RUNNER
                   + ' (target=' + ui.PACKAGE + ')') if self.runner_match else HIDDEN
        elif parts[:3] == ('shell', 'am', 'instrument'):
            self.assertEqual(parts[-1], ui.PACKAGE + '.test/' + ui.RUNNER)
            self.calls.append(parts[-2])
            code, out = self.instrument(parts[-2])
        elif parts[:3] == ('shell', 'am', 'force-stop'):
            self.stops.append(parts)
            self.assertEqual(parts, ('shell', 'am', 'force-stop', 'cn.hongguo.tv.offline.qa'))
            code, out = self.cleanup_code, ''
        else:
            self.fail('unexpected external command')
        return subprocess.CompletedProcess(args, code, out.encode(), HIDDEN.encode())

    def assert_batch(self, status):
        self.assertEqual(ui.main(self.args), 1)
        report = self.reports[-1]
        self.assertFalse(report['passed'])
        self.assertEqual([r['suite'] for r in report['suites']], list(SUITES))
        self.assertEqual([r['ok'] for r in report['suites']], [True, False, True])
        self.assertEqual(len(self.calls), 3)
        self.assertEqual(len(self.stops), 3)
        self.assertNotIn(HIDDEN, self.console.getvalue() + json.dumps(self.reports))
        self.assertNotIn('test-target', self.console.getvalue() + json.dumps(self.reports))
        failed = report['suites'][1]
        self.assertEqual(failed['status'], status)
        self.assertEqual(failed['cleanup'], 'ok')
        return failed

    def test_normal_results_and_no_duplicate_suite(self):
        self.assertEqual(ui.main(self.args + ['--suite', SUITES[-1]]), 0)
        self.assertTrue(self.reports[-1]['passed'])
        self.assertEqual(len(self.stops), 3)
        self.assertEqual(len(self.calls), 3)
        self.assertEqual(self.reports[-1]['suites'][1]['passedMethods'], list(METHODS))

    def test_complete_batch_retains_nine_passes_timeout_and_final_suite(self):
        def instrument(cls):
            if cls.endswith('.PlayerControlsDeviceTest'):
                raise subprocess.TimeoutExpired([HIDDEN], 220)
            return 0, success(cls)
        self.instrument = instrument
        self.assertEqual(ui.main([]), 1)
        report = self.reports[-1]
        self.assertEqual([r['suite'] for r in report['suites']], list(ui.SUITES))
        expected = ['timeout' if name == 'ui.PlayerControls' else 'passed' for name in ui.SUITES]
        self.assertEqual([r['status'] for r in report['suites']], expected)
        self.assertEqual(len(self.stops), len(ui.SUITES))
        for completed, snapshot in enumerate(self.reports):
            self.assertEqual(snapshot['suites'], report['suites'][:completed])
        self.assertFalse(any(snapshot['passed'] for snapshot in self.reports))

    def test_unknown_suite_rejected_before_device_checks(self):
        with patch('sys.stderr', io.StringIO()), self.assertRaises(SystemExit):
            ui.main(['--suite', 'ui.Unlisted'])
        ui.mumu.assert_not_called()
        ui.subprocess.run.assert_not_called()

    def test_initial_isolation_or_installed_hash_failure_never_runs_or_stops_any_package(self):
        with patch.object(ui, 'check_apk', side_effect=RuntimeError('isolation rejected')), \
                self.assertRaises(RuntimeError):
            ui.main(self.args)
        ui.subprocess.run.assert_not_called()
        self.match = False
        with self.assertRaises(RuntimeError):
            ui.main(self.args)
        self.assertFalse(self.calls)
        self.assertFalse(self.stops)

    def test_failed_second_package_check_after_instrument_triggers_no_cleanup(self):
        original = self.command

        def change_test_digest(args, **kwargs):
            result = original(args, **kwargs)
            if self.calls and 'sha256sum' in args and '.test/' in args[-1]:
                result.stdout = b''
            return result

        ui.subprocess.run.side_effect = change_test_digest
        with self.assertRaisesRegex(RuntimeError, 'Installed offline APK'):
            ui.main(self.args)
        self.assertEqual(len(self.calls), 1)
        self.assertFalse(self.stops)
        self.assertEqual(self.reports[-1]['suites'][0]['cleanup'], 'blocked')
        self.assertFalse(self.reports[-1]['suites'][0]['ok'])

    def test_installed_runner_mismatch_never_runs_or_stops_any_package(self):
        self.runner_match = False
        with self.assertRaisesRegex(RuntimeError, 'Installed offline runner mismatch'):
            ui.main(self.args)
        self.assertFalse(self.calls)
        self.assertFalse(self.stops)
        self.assertNotIn(HIDDEN, self.console.getvalue() + json.dumps(self.reports))

    def test_timeout_preserves_completed_methods_and_continues(self):
        def instrument(cls):
            if len(self.calls) == 2:
                partial = record(cls, METHODS[0], 0) + record(cls, METHODS[1], 1) + HIDDEN
                raise subprocess.TimeoutExpired([HIDDEN], 220, output=partial.encode(), stderr=HIDDEN.encode())
            return 0, success(cls)
        self.instrument = instrument
        result = self.assert_batch('timeout')
        self.assertEqual(result['passedMethods'], [METHODS[0]])
        self.assertEqual(result['missing'], [METHODS[1]])

    def test_command_failure_cannot_pass_even_with_success_text(self):
        self.instrument = lambda cls: (7 if len(self.calls) == 2 else 0, success(cls))
        result = self.assert_batch('instrument_error')
        self.assertEqual(result['returnCode'], 7)

    def test_runner_failure_separates_failures_from_missing(self):
        def instrument(cls):
            if len(self.calls) != 2:
                return 0, success(cls)
            return 0, ('INSTRUMENTATION_STATUS: stack=' + HIDDEN + '(PlayerControlsDeviceTest.java:41)\n'
                       + record(cls, METHODS[0], -2) + 'FAILURES!!!\nINSTRUMENTATION_CODE: -1\n')
        self.instrument = instrument
        result = self.assert_batch('failed')
        self.assertEqual(result['failures'], [{'name': METHODS[0], 'code': '-2', 'line': 41}])
        self.assertEqual(result['missing'], [METHODS[1]])

    def test_rank_geometry_progress_does_not_count_as_a_test_result(self):
        cls = 'cn.hongguo.tv.ui.RankingsDeviceTest'
        text = (record(cls, METHODS[0], 1) + geometry_progress()
                + record(cls, METHODS[0], 0) + record(cls, METHODS[1], 1)
                + record(cls, METHODS[1], 0)
                + 'INSTRUMENTATION_RESULT: stream=\nOK (2 tests)\nINSTRUMENTATION_CODE: -1\n')
        result = ui.parse_results(text, cls, list(METHODS))
        self.assertTrue(result['ok'])
        self.assertFalse(result['invalidOutput'])
        self.assertEqual(result['passedMethods'], list(METHODS))
        self.assertEqual(result['expected'], 2)
        self.assertEqual(result['missing'], [])

    def test_rank_geometry_progress_cannot_hide_invalid_or_unfinished_results(self):
        cls = 'cn.hongguo.tv.ui.RankingsDeviceTest'
        progress = geometry_progress()
        for i, bad in enumerate((progress.replace('CODE: 2', 'CODE: 0') + success(cls),
                progress.replace('CODE: 2', 'CODE: -2') + success(cls),
                progress.replace('viewport-v1', HIDDEN) + success(cls),
                progress.replace('displayPixels=1280x720', 'stack=' + HIDDEN) + success(cls),
                progress.replace('CODE: 2', 'class=' + cls + '\nINSTRUMENTATION_STATUS_CODE: 2')
                + success(cls), progress + record(cls, METHODS[0], 1),
                success(cls) + progress,
                progress + success(cls.replace('Rankings', 'PlayerControls')))):
            with self.subTest(case=i):
                result = ui.parse_results(bad, cls, list(METHODS))
                self.assertFalse(result['ok'])
                self.assertNotIn(HIDDEN, json.dumps(result))

    def test_search_geometry_progress_is_not_a_result_or_a_secret_channel(self):
        cls = 'cn.hongguo.tv.ui.SearchGridDeviceTest'
        fields = {'searchGridProbe': 'viewport-v1', 'resultCount': '20', 'viewportWidth': '864',
                  'viewportHeight': '420', 'firstCardWidth': '282', 'firstCardHeight': '96',
                  'fullyVisibleCards': '12'}
        progress = ''.join('INSTRUMENTATION_STATUS: ' + key + '=' + value + '\n' for key, value in fields.items())
        progress += 'INSTRUMENTATION_STATUS_CODE: 2\n'
        self.assertTrue(ui.parse_results(progress + success(cls), cls, list(METHODS))['ok'])
        for bad in (progress.replace('CODE: 2', 'CODE: 0'),
                    progress.replace('searchGridProbe=viewport-v1', 'searchGridProbe=' + HIDDEN),
                    progress.replace('resultCount=20', 'stack=' + HIDDEN),
                    progress + record(cls, METHODS[0], 1), success(cls) + progress):
            result = ui.parse_results(bad + (success(cls) if not bad.endswith(success(cls)) else ''), cls, list(METHODS))
            self.assertFalse(result['ok'])
            self.assertNotIn(HIDDEN, json.dumps(result))

    def test_no_false_success_from_incomplete_or_conflicting_output(self):
        cls = 'cn.hongguo.tv.ui.PlayerControlsDeviceTest'
        text = success(cls)
        for i, bad in enumerate((text.replace('CODE: -1', 'CODE: -10'), text + 'INSTRUMENTATION_FAILED: ' + HIDDEN,
                text.replace('OK (2 tests)', 'OK (1 test)'), text.replace(cls, cls + 'Other'),
                record(cls, METHODS[0], 0) + text, record(cls, 'testUnexpected', -1) + text,
                text + 'INSTRUMENTATION_CODE: -1', text.replace('testFirst', 'testFirst-extra'),
                text.replace('OK (2 tests)', HIDDEN + ' OK (2 tests)'), text.replace('CODE: 0', 'CODE: 0x'),
                text + record(cls, METHODS[0], 1))):
            with self.subTest(case=i):
                self.instrument = lambda ignored: (0, bad)
                self.assertEqual(ui.main(['--suite', SUITES[1]]), 1)
                self.assertFalse(self.reports[-1]['passed'])
                self.assertNotIn(HIDDEN, json.dumps(self.reports))

    def test_change_of_device_readiness_or_qa_hash_aborts_before_force_stop(self):
        for key, bad in (('target', 'other-target'), ('ready', False), ('match', False),
                         ('runner_match', False)):
            with self.subTest(key=key):
                self.calls.clear()
                previous = getattr(self, key)
                def instrument(cls):
                    setattr(self, key, bad)
                    raise subprocess.TimeoutExpired([HIDDEN], 220)
                self.instrument = instrument
                with self.assertRaises(RuntimeError):
                    ui.main(self.args)
                setattr(self, key, previous)
                self.assertEqual(len(self.calls), 1)
                self.assertFalse(self.stops)
                self.assertFalse(self.reports[-1]['passed'])
                self.assertEqual(self.reports[-1]['suites'][0]['status'], 'timeout')
                self.assertEqual(self.reports[-1]['suites'][0]['missing'], list(METHODS))

    def test_cleanup_failure_stops_batch(self):
        self.cleanup_code = 1
        with self.assertRaises(RuntimeError):
            ui.main(self.args)
        self.assertEqual(len(self.calls), 1)
        self.assertEqual(len(self.stops), 1)
        self.assertFalse(self.reports[-1]['passed'])
        self.assertEqual(self.reports[-1]['suites'][0]['cleanup'], 'failed')


if __name__ == '__main__':
    unittest.main()
