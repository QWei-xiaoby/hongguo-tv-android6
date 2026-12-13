"""Run only the dedicated SQLite fixture in the installed isolated QA package.

The custom runner suppresses application startup. No registration, signer,
remote content or user-account operation is requested by this command.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'cn.hongguo.tv.qa'
TEST = 'cn.hongguo.tv.cache.HistoryStoreDeviceTest'
RUNNER = PACKAGE + '.test/cn.hongguo.tv.cache.HistoryStoreOfflineRunner'
EXPECTED_TESTS = 8
STATE_FILES = (
    'no_backup/installation-identity-v1.json',
    'no_backup/installation-identity-v1.json.bak',
    'shared_prefs/hg_device.xml',
    'shared_prefs/hg_account.xml',
)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--install', action='store_true')
    args = parser.parse_args()
    adb_path = Path.home() / 'AppData/Local/Android/Sdk/platform-tools/adb.exe'

    def adb(*parts, timeout=30):
        return subprocess.run([str(adb_path), '-s', args.serial, *parts], capture_output=True, timeout=timeout)

    def snapshots():
        result = {}
        for name in STATE_FILES:
            read = adb('shell', 'run-as', PACKAGE, 'cat', name)
            if read.returncode:
                if b'No such file' not in read.stdout + read.stderr:
                    raise RuntimeError('Cannot verify isolated QA state')
                result[name] = None
            else:
                result[name] = hashlib.sha256(read.stdout).hexdigest()
        return result

    def installed_hash(package):
        result = adb('shell', 'pm', 'path', package)
        paths = [line[8:] for line in result.stdout.decode('utf-8', errors='replace').splitlines()
                 if line.startswith('package:')]
        if result.returncode or len(paths) != 1 or not paths[0].startswith('/data/app/'):
            raise RuntimeError('Cannot inspect isolated QA APK')
        digest = adb('shell', 'sha256sum', paths[0])
        match = re.match(rb'^([0-9a-fA-F]{64})\s', digest.stdout)
        if digest.returncode or not match:
            raise RuntimeError('Cannot verify installed QA APK hash')
        return match.group(1).decode().lower()

    def check_apk(path, expected_package, *, offline_runner=False):
        tools = list((adb_path.parent.parent / 'build-tools').glob('*/aapt2.exe'))
        if not tools:
            raise RuntimeError('Cannot verify the local APK manifest')
        aapt = max(tools, key=lambda p: tuple(int(n) for n in re.findall(r'\d+', p.parent.name)))
        badging = subprocess.run([str(aapt), 'dump', 'badging', str(path)],
                                 capture_output=True, timeout=30)
        package = re.search(rb"^package: name='([^']+)'", badging.stdout)
        if badging.returncode or not package or package.group(1).decode() != expected_package:
            raise RuntimeError('Local APK package is outside the isolated QA target')
        if offline_runner:
            manifest = subprocess.run([str(aapt), 'dump', 'xmltree', str(path),
                                       '--file', 'AndroidManifest.xml'],
                                      capture_output=True, timeout=30)
            text = manifest.stdout.decode('utf-8', errors='replace')
            entries = re.split(r'(?m)^\s*E: instrumentation[^\n]*\n', text)[1:]
            runner_class = RUNNER.split('/', 1)[1]
            correct_name = len(entries) == 1 and re.search(
                r'android:name\b[^\n]*"' + re.escape(runner_class) + r'"', entries[0])
            correct_target = len(entries) == 1 and re.search(
                r'android:targetPackage\b[^\n]*"' + re.escape(PACKAGE) + r'"', entries[0])
            if manifest.returncode or not correct_name or not correct_target:
                raise RuntimeError('Build with -PhistorySqliteOnly=true before running this fixture')

    qa = max((ROOT / 'app/build/outputs/apk/debug').glob('*-qa-debug.apk'), key=lambda p: p.stat().st_mtime)
    test = ROOT / 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
    check_apk(qa, PACKAGE)
    check_apk(test, PACKAGE + '.test', offline_runner=True)
    if adb('get-state').stdout.strip() != b'device':
        raise RuntimeError('Selected QA device is unavailable')
    if adb('shell', 'am', 'force-stop', PACKAGE).returncode:
        raise RuntimeError('Cannot stop only the isolated QA package')
    before = snapshots()
    if args.install:
        for path in (qa, test):
            installed = adb('install', '-r', str(path), timeout=120)
            if installed.returncode or b'Success' not in installed.stdout:
                raise RuntimeError('Isolated QA installation failed')
    hashes = {'qa': hashlib.sha256(qa.read_bytes()).hexdigest(),
              'test': hashlib.sha256(test.read_bytes()).hexdigest()}
    if installed_hash(PACKAGE) != hashes['qa'] or installed_hash(PACKAGE + '.test') != hashes['test']:
        raise RuntimeError('Installed QA packages differ from the local build')
    out = ROOT / '_work/continuation-history-offline'
    out.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    try:
        run = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'class', TEST, RUNNER, timeout=120)
        log = (run.stdout + run.stderr).decode('utf-8', errors='replace')
        (out / 'sqlite-device.log').write_text(log, encoding='utf-8')
    finally:
        adb('shell', 'am', 'force-stop', PACKAGE)
    after = snapshots()
    matched = re.search(r'OK \((\d+) tests?\)', log)
    passed = run.returncode == 0 and bool(matched) and int(matched.group(1)) == EXPECTED_TESTS and before == after and all(
        marker in log for marker in ('applicationStartupSuppressed=true', 'testThreadNetworkForbidden=true'))
    if any(marker in log for marker in ('FAILURES!!!', 'INSTRUMENTATION_FAILED', 'Process crashed')):
        passed = False
    evidence = {
        'passed': passed, 'tests': int(matched.group(1)) if matched else 0,
        'expectedTests': EXPECTED_TESTS, 'localApkManifestVerified': True,
        'seconds': round(time.monotonic() - started, 3), 'runner': RUNNER,
        'applicationStartupSuppressed': 'applicationStartupSuppressed=true' in log,
        'testThreadNetworkForbidden': 'testThreadNetworkForbidden=true' in log,
        'identityAndAccountFilesUnchanged': before == after,
        'stateFileExistence': {name: value is not None for name, value in after.items()},
        'qaApkHashes': hashes, 'operationTargetsQaOnly': True,
        'scope': 'real Android SQLite; generated fixture records; no login/session or remote endpoint verification',
    }
    (out / 'sqlite-device.json').write_text(json.dumps(evidence, indent=2), encoding='utf-8')
    print(json.dumps(evidence))
    if not passed:
        print('SQLite fixture did not pass; inspect the local evidence log')
    return 0 if passed else 1


if __name__ == '__main__':
    sys.exit(main())
