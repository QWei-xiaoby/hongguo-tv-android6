"""Run explicit anonymous QA suites and retain actual instrumentation verdicts."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
ADB = Path(os.environ.get('ANDROID_HOME', str(Path.home() / 'AppData/Local/Android/Sdk'))) / 'platform-tools/adb.exe'
PACKAGE = 'cn.hongguo.tv.qa'
GROUPS = {
    'fixtures': [
        'account.FavoriteContractDeviceTest', 'cache.HistoryStoreDeviceTest',
        'ui.AccountRemoteDeviceTest', 'ui.AccountFormDeviceTest', 'ui.AccountQrUiDeviceTest',
        'ui.ImageLoaderDeviceTest', 'ui.SearchAndFocusDeviceTest', 'ui.RankingsDeviceTest',
        'ui.HomeResumeDeviceTest', 'ui.CatalogRefreshDeviceTest', 'ui.FeaturedFallbackDeviceTest',
        'ui.PlayerControlsDeviceTest', 'ui.PlayerLifecycleDeviceTest', 'ui.PlayerSeasonDeviceTest',
        'ui.EpisodePrefetchDeviceTest', 'ui.SeasonTrackFallbackDeviceTest', 'media.EpisodeIntegrityDeviceTest',
        'update.UpdateTransferDeviceTest',
    ],
    'read': ['api.LiveReadOnlyEndpointDeviceTest', 'api.SearchLiveDeviceTest'],
    'boards': ['api.RankingsLiveDeviceTest', 'api.RankMatrixDeviceTest'],
    'native': ['sign.NativeSignerDeviceTest'],
    'qr': ['account.QrAnonymousLiveDeviceTest'],
    'media': ['media.MobilePlaybackDeviceTest', 'ui.SeriesSeasonsDeviceTest',
              'ui.PlayerSeasonLiveDeviceTest', 'ui.TvUiDeviceTest',
              'api.PlayerActivityLiveTest', 'api.PlayerSwitchLiveTest'],
    'search-journey': ['api.OfficialWebSearchDeviceTest', 'ui.SearchJourneyLiveDeviceTest'],
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--group', choices=sorted(GROUPS), required=True)
    parser.add_argument('--label', default='final')
    parser.add_argument('--install', action='store_true')
    parser.add_argument('--timeout', type=int, default=600)
    parser.add_argument('--start-at', help='Resume at this class within the selected group')
    parser.add_argument('--only-class', help='Run only this class within the selected group')
    args = parser.parse_args()
    selected = GROUPS[args.group]
    if args.only_class:
        if args.only_class not in selected or args.start_at:
            parser.error('only-class must name a group class and cannot combine with start-at')
        selected = [args.only_class]
    if args.start_at:
        if args.start_at not in selected:
            parser.error('start-at must name a class in the selected group')
        selected = selected[selected.index(args.start_at):]
    if not re.fullmatch('[A-Za-z0-9_-]+', args.label):
        parser.error('label must contain only letters, digits, underscores or hyphens')
    work = ROOT / '_work/tv-full-audit' / args.label
    work.mkdir(parents=True, exist_ok=True)

    def adb(*parts, timeout=40):
        return subprocess.run([str(ADB), '-s', args.serial, *parts], capture_output=True,
                              timeout=timeout, encoding='utf-8', errors='replace')

    def anonymous():
        # Read into memory only. Never echo session preferences or include them in reports.
        result = adb('shell', 'run-as', PACKAGE, 'cat', 'shared_prefs/hg_account.xml')
        if result.returncode:
            if 'No such file' in result.stderr + result.stdout:
                return
            raise RuntimeError('Cannot verify isolated QA account state')
        try:
            account = ET.fromstring(result.stdout)
        except ET.ParseError:
            raise RuntimeError('Cannot parse isolated QA account state') from None
        if any(node.get('name') in ('cookie', 'token') and (node.text or '').strip() for node in account):
            raise RuntimeError('QA app contains a login session; anonymous suites must not use it')

    if adb('get-state').stdout.strip() != 'device':
        raise RuntimeError('Selected QA device is not connected')
    if args.install:
        apks = sorted((ROOT / 'app/build/outputs/apk/debug').glob('*-qa-debug.apk'),
                      key=lambda path: path.stat().st_mtime)
        test_apk = ROOT / 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
        if not apks or not test_apk.is_file():
            raise RuntimeError('Build Debug and AndroidTest first')
        for path in (apks[-1], test_apk):
            installed = adb('install', '-r', str(path), timeout=120)
            if installed.returncode or 'Success' not in installed.stdout:
                raise RuntimeError('Isolated QA package installation failed')
    anonymous()
    muted = adb('shell', 'cmd', 'media_session', 'volume', '--stream', '3', '--set', '0')
    if muted.returncode:
        raise RuntimeError('Cannot mute device before playback and lifecycle checks')
    results = []
    for name in selected:
        anonymous()
        full = 'cn.hongguo.tv.' + name
        started = time.monotonic()
        try:
            run = adb('shell', 'am', 'instrument', '-w', '-r', '-e', 'class', full,
                      PACKAGE + '.test/android.test.InstrumentationTestRunner', timeout=args.timeout)
            output = run.stdout + run.stderr
            match = re.search(r'OK \((\d+) tests?\)', output)
            count = match or re.search(r'Tests run:\s*(\d+)', output) or re.search(r'numtests=(\d+)', output)
            passed = run.returncode == 0 and bool(match) and not any(value in output for value in (
                'FAILURES!!!', 'Process crashed', 'INSTRUMENTATION_FAILED', 'INSTRUMENTATION_ABORTED'))
            (work / (name + '.log')).write_text(output, encoding='utf-8')
            result = {'class': full, 'passed': passed, 'tests': int(count.group(1)) if count else 0,
                      'passedTerminals': len(re.findall(r'INSTRUMENTATION_STATUS_CODE: 0\b', output)),
                      'failureTerminals': len(re.findall(r'INSTRUMENTATION_STATUS_CODE: -(?:1|2)\b', output)),
                      'runnerAborted': 'INSTRUMENTATION_ABORTED' in output,
                      'runnerProcessCrashed': 'Process crashed' in output}
        except subprocess.TimeoutExpired:
            adb('shell', 'am', 'force-stop', PACKAGE)
            result = {'class': full, 'passed': False, 'tests': 0, 'timedOut': True}
        result['seconds'] = round(time.monotonic() - started, 2)
        results.append(result)
        print(json.dumps(result, ensure_ascii=False), flush=True)
        (work / (args.group + '-result.json')).write_text(json.dumps({
            'group': args.group, 'passed': all(row['passed'] for row in results),
            'isolatedPackage': PACKAGE, 'anonymous': True, 'mediaMuted': True,
            'selectedClasses': selected,
            'deviceSerialSha256Prefix': __import__('hashlib').sha256(args.serial.encode()).hexdigest()[:12],
            'results': results,
        }, ensure_ascii=False, indent=2), encoding='utf-8')
    return 0 if all(row['passed'] for row in results) else 1


if __name__ == '__main__':
    sys.exit(main())
