"""Verify and run the networkless debug fixtures only on MuMu instance 0."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '_work/offline-ui'
PACKAGE = 'cn.hongguo.tv.offline.qa'
RUNNER = 'android.test.InstrumentationTestRunner'
SUITES = ('ui.SearchAndFocus', 'ui.CatalogRefresh', 'ui.Rankings', 'ui.HomeResume',
          'cache.HistoryStore', 'account.FavoriteContract', 'ui.AccountRemote',
          'ui.AccountForm', 'ui.AccountQrUi', 'ui.PlayerControls', 'ui.PlayerSeason',
          'ui.SearchGrid', 'ui.PlayerQuickSettings', 'ui.TouchActivation', 'ui.PlayerScreenAwake')


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


class CommandFailed(RuntimeError):
    def __init__(self, result):
        super().__init__('Local verification command failed')
        self.returncode = result.returncode
        self.stdout = result.stdout


def checked(*cmd, timeout=30):
    result = subprocess.run(cmd, capture_output=True, timeout=timeout)
    if result.returncode:
        raise CommandFailed(result)
    return result.stdout.decode('utf-8', 'replace').strip()


def mumu(manager):
    info = json.loads(checked(manager, 'info', '-v', '0'))
    require(str(info.get('index')) == '0' and info.get('error_code') == 0
            and info.get('is_android_started') is True, 'MuMu 0 is not running')
    port = int(info.get('adb_port', 0))
    require(0 < port < 65536, 'MuMu 0 has no ADB port')
    return '127.0.0.1:' + str(port)


def check_apk(aapt, path, package):
    badge = checked(aapt, 'dump', 'badging', path)
    tree = checked(aapt, 'dump', 'xmltree', path, 'AndroidManifest.xml')
    require(badge.startswith("package: name='" + package + "'")
            and 'application-debuggable' in badge and 'uses-permission' not in badge
            and 'E: uses-permission' not in tree and 'sharedUserId' not in tree,
            'Unexpected package, permissions or non-debug build')
    if package == PACKAGE:
        require('"android.app.Application"' in tree and 'E: instrumentation' not in tree,
                'Expected the offline application entry point')
    else:
        require(tree.count('E: instrumentation') == 1 and '"' + RUNNER + '"' in tree
                and re.search(r'android:targetPackage[^\n]*="' + re.escape(PACKAGE) + '"', tree),
                'Instrumentation target mismatch')
    with zipfile.ZipFile(path) as archive:
        require(not any(name.endswith('.so') or (name.startswith('assets/')
                        and (package == PACKAGE or name != 'assets/prefetch-fixture.mp4'))
                        for name in archive.namelist()), 'Unexpected application asset or native library')
    return hashlib.sha256(path.read_bytes()).hexdigest()


def rank_geometry_progress(record, cls):
    """Recognize the fixture's geometry-only sendStatus(2), never a test result."""
    if cls != 'cn.hongguo.tv.ui.RankingsDeviceTest':
        return False
    patterns = {
        'rankGridProbe': r'viewport-v1',
        'displayPixels': r'\d{1,6}x\d{1,6}',
        'density': r'\d{1,4}(?:\.\d{1,8})?',
        'fontScale': r'\d{1,4}(?:\.\d{1,8})?',
        'viewportPixels': r'\d{1,6}x\d{1,6}',
        'gridPixels': r'\d{1,6}x\d{1,6}',
        'firstTwelveCardGeometry': (r'\d{1,2}:-?\d{1,6},-?\d{1,6},\d{1,6},\d{1,6}/\d{1,6},\d{1,6}'
                                   r'(?:;\d{1,2}:-?\d{1,6},-?\d{1,6},\d{1,6},\d{1,6}/\d{1,6},\d{1,6}){0,11}'),
    }
    fields = [re.fullmatch(r'INSTRUMENTATION_STATUS: ([A-Za-z][A-Za-z0-9]*)=(.*)', line)
              for line in record.splitlines()]
    return (len(fields) == len(patterns) and all(fields)
            and {field[1] for field in fields} == set(patterns)
            and all(re.fullmatch(patterns[field[1]], field[2]) for field in fields))


def search_geometry_progress(record, cls):
    """Only this fixture's fixed geometry status may be ignored as a non-result."""
    if cls != 'cn.hongguo.tv.ui.SearchGridDeviceTest':
        return False
    patterns = {'searchGridProbe': r'viewport-v1', 'resultCount': r'\d{1,5}',
                'viewportWidth': r'\d{1,6}', 'viewportHeight': r'\d{1,6}',
                'firstCardWidth': r'\d{1,6}', 'firstCardHeight': r'\d{1,6}',
                'fullyVisibleCards': r'\d{1,5}'}
    fields = [re.fullmatch(r'INSTRUMENTATION_STATUS: ([A-Za-z][A-Za-z0-9]*)=(.*)', line)
              for line in record.splitlines()]
    return (len(fields) == len(patterns) and all(fields)
            and {field[1] for field in fields} == set(patterns)
            and all(re.fullmatch(patterns[field[1]], field[2]) for field in fields))


def parse_results(log, cls, expected):
    # Match complete fields and terminal records. Never persist the raw device output.
    passed, failures, started, finished = [], [], set(), set()
    fields, end_codes, summaries = [], [], []
    invalid = False
    filename = re.escape(cls.rsplit('.', 1)[-1] + '.java')
    for line in log.splitlines():
        line = line.strip()
        if line.startswith('INSTRUMENTATION_STATUS:'):
            fields.append(line)
        elif line.startswith('INSTRUMENTATION_STATUS_CODE:'):
            status = re.fullmatch(r'INSTRUMENTATION_STATUS_CODE:\s*(-?\d{1,3})', line)
            record = '\n'.join(fields)
            fields.clear()
            tests = re.findall(r'(?m)^INSTRUMENTATION_STATUS: test=(.*)$', record)
            classes = re.findall(r'(?m)^INSTRUMENTATION_STATUS: class=(.*)$', record)
            if (status and status[1] == '2' and not tests and not classes
                    and not end_codes and not summaries
                    and (rank_geometry_progress(record, cls) or search_geometry_progress(record, cls))):
                continue
            if (not status or len(tests) != 1 or tests[0] not in expected or classes != [cls]
                    or end_codes or summaries or tests[0] in finished):
                invalid = True
                continue
            test, code = tests[0], status[1]
            if code == '1':
                if test in started:
                    invalid = True
                started.add(test)
                continue
            finished.add(test)
            if code == '0':
                passed.append(test)
            else:
                source = re.search(r'\(' + filename + r':(\d{1,7})\)', record)
                failures.append({'name': test, 'code': code, 'line': int(source[1]) if source else None})
        elif line.startswith('INSTRUMENTATION_CODE:'):
            end_codes.append(line)
            if not summaries:
                invalid = True
        elif re.fullmatch(r'(?:INSTRUMENTATION_RESULT: stream=\s*)?OK \(\d+ tests?\)', line):
            summaries.append(re.search(r'\((\d+) ', line)[1])
        elif line.startswith(('INSTRUMENTATION_FAILED:', 'INSTRUMENTATION_ABORTED:',
                              'INSTRUMENTATION_RESULT: shortMsg=', 'FAILURES!!!')):
            invalid = True
        elif fields:
            # The runner may continue a failure's stack on subsequent lines.
            fields.append(line)
    ok = (not invalid and not fields and not failures and sorted(passed) == expected
          and end_codes == ['INSTRUMENTATION_CODE: -1'] and summaries == [str(len(expected))])
    return {'ok': ok, 'expected': len(expected), 'passed': len(passed), 'passedMethods': passed,
            'failures': failures, 'missing': sorted(set(expected) - finished), 'invalidOutput': invalid}


def run_suite(adb, name):
    require(name in SUITES, 'Unexpected offline suite')
    cls = 'cn.hongguo.tv.' + name + 'DeviceTest'
    path = ROOT / 'app/src/androidTest/java' / (cls.replace('.', '/') + '.java')
    expected = sorted(re.findall(r'public\s+void\s+(test\w+)\s*\(', path.read_text('utf-8')))
    require(expected and len(expected) == len(set(expected)), 'Invalid test list')
    start = time.monotonic()
    status, return_code = None, 0
    try:
        log = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'class', cls,
                  PACKAGE + '.test/' + RUNNER, timeout=220)
    except subprocess.TimeoutExpired as error:
        status, return_code, log = 'timeout', None, error.stdout or b''
    except CommandFailed as error:
        status, return_code, log = 'instrument_error', error.returncode, error.stdout or b''
    if isinstance(log, bytes):
        log = log.decode('utf-8', 'replace')
    result = parse_results(log, cls, expected)
    result['ok'] = result['ok'] and status is None
    result.update(suite=name, status=status or ('passed' if result['ok'] else 'failed'),
                  returnCode=return_code, seconds=round(time.monotonic() - start, 2))
    return result


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--install', action='store_true', help='Install or replace only the offline QA pair')
    parser.add_argument('--suite', action='append', choices=SUITES)
    parser.add_argument('--manager', type=Path, default=Path(os.environ['ProgramFiles']) / 'Netease/MuMu/nx_main/MuMuManager.exe')
    parser.add_argument('--sdk', type=Path, default=Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
    args = parser.parse_args(argv)
    suites = tuple(dict.fromkeys(args.suite or SUITES))
    target = mumu(args.manager)
    adb_tool = args.sdk / 'platform-tools/adb.exe'
    aapt = max((args.sdk / 'build-tools').glob('*/aapt.exe'),
               key=lambda p: tuple(map(int, re.findall(r'\d+', p.parent.name))))
    base = OUT / 'build/outputs/apk'
    apps = list((base / 'debug').glob('*-qa-debug.apk'))
    require(len(apps) == 1, 'Expected one offline QA build')
    paths = {PACKAGE: apps[0], PACKAGE + '.test': base / 'androidTest/debug/app-debug-androidTest.apk'}
    hashes = {pkg: check_apk(aapt, path, pkg) for pkg, path in paths.items()}

    def adb(*parts, timeout=30):
        return checked(adb_tool, '-s', target, *parts, timeout=timeout)

    def check_target():
        require(target == mumu(args.manager), 'MuMu target changed')
        require(adb('get-state') == 'device' and adb('shell', 'getprop', 'sys.boot_completed') == '1',
                'Selected MuMu instance is not ready')

    def verify_installed_pair():
        check_target()
        for package, digest in hashes.items():
            location = adb('shell', 'pm', 'path', package)
            require(re.fullmatch(r'package:/data/app/[a-zA-Z0-9_./=~+-]+/base\.apk', location),
                    'Cannot verify installed offline APK')
            checksum = adb('shell', 'sha256sum', location[8:]).split()
            require(checksum and checksum[0] == digest, 'Installed offline APK differs from the verified APK')
        require(adb('shell', 'pm', 'list', 'instrumentation', PACKAGE)
                == 'instrumentation:' + PACKAGE + '.test/' + RUNNER + ' (target=' + PACKAGE + ')',
                'Installed offline runner mismatch')
        require(target == mumu(args.manager), 'MuMu target changed')

    if args.install:
        for package, path in paths.items():
            check_target()
            require('Success' in adb('install', '-r', '-t', path, timeout=120), 'Offline QA installation failed')
    verify_installed_pair()

    output = OUT / ('partial.json' if args.suite else 'results.json')
    report = {'target': 'MuMu 0', 'apkSha256': hashes, 'installedHashesMatch': True,
              'networkPermission': False, 'appNativeLibraries': False, 'appStartupSuppressed': True,
              'expectedSuites': list(suites), 'suites': [], 'passed': False}
    output.write_text(json.dumps(report, indent=2), encoding='utf-8')
    for name in suites:
        if report['suites']:
            verify_installed_pair()
        result = run_suite(adb, name)
        report['suites'].append(result)
        result['cleanup'] = 'blocked'
        try:
            # Even after a timeout the emulator or either installed APK may have changed.
            verify_installed_pair()
            result['cleanup'] = 'failed'
            require(not adb('shell', 'am', 'force-stop', PACKAGE), 'Offline QA cleanup failed')
            result['cleanup'] = 'ok'
        finally:
            result['ok'] = result['ok'] and result['cleanup'] == 'ok'
            report['passed'] = len(report['suites']) == len(suites) and all(r['ok'] for r in report['suites'])
            output.write_text(json.dumps(report, indent=2), encoding='utf-8')
            print(name, result['passed'], '/', result['expected'], result['status'],
                  'missing', len(result['missing']), 'cleanup', result['cleanup'], flush=True)
    return 0 if report['passed'] else 1


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired, zipfile.BadZipFile) as error:
        sys.exit(str(error) if isinstance(error, RuntimeError) else type(error).__name__)
