"""Production-path anonymous live checks, on explicit MuMu 0 QA installations only."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
import zipfile

ROOT = Path(__file__).resolve().parents[1]
CLASSES = {'identity': 'cn.hongguo.tv.account.DeviceIdentityLiveDeviceTest',
           'diagnostics': 'cn.hongguo.tv.sign.NativeSignerInitializationDeviceTest',
           'host-probe': 'cn.hongguo.tv.api.CandidateModelHostDeviceTest',
           'signer': 'cn.hongguo.tv.sign.NativeSignerDeviceTest',
           'endpoints': 'cn.hongguo.tv.api.LiveReadOnlyEndpointDeviceTest',
           'journey': 'cn.hongguo.tv.ui.SearchJourneyLiveDeviceTest'}


def need(condition, message):
    if not condition:
        raise RuntimeError(message)


def run(command, timeout=30):
    return subprocess.run([str(p) for p in command], capture_output=True, timeout=timeout)


def text(command, timeout=30):
    result = run(command, timeout)
    need(result.returncode == 0, 'Verification command failed: ' + Path(command[0]).name)
    return result.stdout.decode('utf-8', 'replace').strip()


def target(manager):
    info = json.loads(text([manager, 'info', '-v', '0']))
    need(str(info.get('index')) == '0' and info.get('error_code') == 0
         and info.get('is_android_started') is True and 0 < int(info.get('adb_port', 0)) < 65536,
         'MuMu 0 is not ready')
    return '127.0.0.1:' + str(int(info['adb_port']))


def parse(log, cls, names):
    finished, passed, failed, diagnostics = [], [], [], []
    for block in re.finditer(r'(.*?)INSTRUMENTATION_STATUS_CODE:\s*(-?\d+)', log, re.S):
        record, code = block.groups()
        if code == '2':
            fields = re.findall(r'(?m)^INSTRUMENTATION_STATUS: (\w+)=([^\r\n]*)', record)
            diagnostic = {}
            for key, value in fields:
                # Allow fixed types and labels only; no response, credentials or identifiers.
                if key in ('processBits', 'registrationAttempts', 'businessCode', 'itemCount', 'httpStatus',
                           'changedSurfacePairs', 'decodedHeight', 'decodedWidth', 'detailEpisodeCount',
                           'episodeLoadWorkers', 'finalEpisodeIndex', 'manualRetryActions', 'navigationDownKeys',
                           'positionAdvanceMillis', 'resultCount', 'selectedEpisodeIndex', 'surfaceCopies',
                           'observationMillis', 'literalTitleMatchCount', 'quickControlHeight',
                           'quickWindowHeight', 'speedTargetIndex', 'qualityTargetIndex',
                           'qualityPositionDriftMillis', 'selectedResultIndex') and re.fullmatch(r'-?\d{1,6}', value):
                    diagnostic[key] = int(value)
                elif key in ('durableReceipt', 'restartRestoresWithoutCallback', 'structurePresent', 'continuation',
                             'publishedIdentity', 'durableCandidate', 'afterLoadHttpManager',
                             'afterEnvironmentHttpManager', 'afterSdkHttpManager', 'environmentCompleted',
                             'sdkInitializeAccepted', 'nativeLoaded', 'sdkInitialized', 'httpManagerPresent',
                             'filesDirectoryRequested', 'certificatePresent', 'certificateRequested',
                             'certificateProvided', 'certificateMissingAtCallback', 'httpManagerCallbackSeen',
                             'nativeSignedAfterCommittedRestore', 'startupValidationOccurred', 'startupSignerReady',
                             'activeEpisodeLoad', 'allSourcesFailedIndicated', 'connectionRefusedIndicated',
                             'correctNextIndex', 'decoderPresent', 'defaultHttpsRouteDirect',
                             'defaultHttpsRouteInspectionFailed', 'destroyed', 'detailOpenedByResult',
                             'dnsFailureIndicated', 'episodeWorkerBlocked', 'expectedIndex', 'expectedSeries',
                             'finishing', 'foreground', 'initialSearchSucceeded', 'journeySucceeded',
                             'manualRetryExecuted', 'manualRetryRequested', 'networkTimeoutIndicated',
                             'pendingFile', 'pickerDismissedAfterRemoteConfirm', 'prepared',
                             'productionEpisodePickerOpened', 'proxyHostPropertyPresent', 'restrictedCodeShown',
                             'selectedEpisodeHistorySaved', 'selectedQueryRelated', 'selectedTitlePresentInDetail',
                             'signerReady', 'suggestionSourceShown', 'surfaceChanged', 'surfaceNonBlank',
                             'surfaceReady', 'terminalFailure', 'websiteWarningShown', 'workerInDecrypt',
                             'workerInDownload', 'workerInModelHttp', 'workerInSocketRead', 'workerInVideoModel',
                             'workerInVideoValidation', 'firstTitleLiterallyMatchesQuery',
                             'allTitlesLiterallyMatchQuery', 'selectedSearchIdentityMatchesPlayer',
                             'quickControlsVisible', 'quickSameWindow', 'quickNoWholeWindowDim',
                             'quickPlayingUnchanged', 'quickGeometryBounded', 'qualityChoiceNoReload',
                             'speedChoiceNoReload', 'speedApplied', 'speedChoicePersisted',
                             'playbackIntentUnchanged', 'qualityChoicePersisted', 'qualitySameEpisode',
                             'qualitySingleReload', 'qualityPositionPreserved', 'qaPreferencesRestored') and value in ('true', 'false'):
                    diagnostic[key] = value == 'true'
                elif key == 'responseEmpty' and value in ('true', 'false'):
                    diagnostic[key] = value == 'true'
                elif key in ('identityCheck', 'endpointCheck', 'failureType', 'identityPhase',
                             'signerStage', 'validationStage', 'journeyStage',
                             'fixedPlaybackStage') and re.fullmatch(r'[A-Za-z][A-Za-z_/-]{0,99}', value):
                    diagnostic[key] = value
            if diagnostic:
                diagnostics.append(diagnostic)
            continue
        methods = re.findall(r'(?m)^INSTRUMENTATION_STATUS: test=(test\w+)\s*$', record)
        classes = re.findall(r'(?m)^INSTRUMENTATION_STATUS: class=([A-Za-z0-9_.]+)\s*$', record)
        if code == '1':
            continue
        if len(methods) != 1 or methods[0] not in names or classes != [cls] or methods[0] in finished:
            failed.append({'method': 'INVALID_RUNNER_RECORD', 'code': code})
            continue
        method = methods[0]
        finished.append(method)
        if code == '0':
            passed.append(method)
        else:
            line = re.search(r'\(' + re.escape(cls.rsplit('.', 1)[-1]) + r'\.java:(\d+)\)', record)
            stage = re.search(r'\b(PENDING_[A-Z_]+|LEGACY_[A-Z_]+)\b', record)
            failed.append({'method': method, 'code': code, 'line': int(line[1]) if line else None,
                           'identityStage': stage[1] if stage else None})
    summaries = re.findall(r'(?m)^OK \((\d+) tests?\)\s*$', log)
    terminal = re.findall(r'(?m)^INSTRUMENTATION_CODE:\s*(-?\d+)\s*$', log)
    ok = (not failed and sorted(passed) == sorted(names) and summaries == [str(len(names))]
          and terminal == ['-1'] and not any(s in log for s in ('INSTRUMENTATION_FAILED:', 'Process crashed')))
    return {'ok': ok, 'expected': len(names), 'passed': len(passed), 'passedMethods': passed,
            'failed': failed, 'missing': sorted(set(names) - set(passed)), 'diagnostics': diagnostics}


def journey_flags(suites, verify_quick=False, verify_quick_quality=False):
    need(not verify_quick_quality or verify_quick, '--verify-quick-quality requires --verify-quick')
    need(not (verify_quick or verify_quick_quality) or 'journey' in suites,
         'Quick settings verification requires a journey suite')
    result = ['-e', 'verifyQuick', 'true'] if verify_quick else []
    if verify_quick_quality:
        result.extend(['-e', 'verifyQuickQuality', 'true'])
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--abi', required=True, choices=('arm32', 'arm64'))
    parser.add_argument('--install', action='store_true')
    parser.add_argument('--suite', action='append', choices=tuple(CLASSES))
    parser.add_argument('--search-query', help='Explicit public title for the journey; the query is never written to evidence')
    parser.add_argument('--verify-quick', action='store_true',
                        help='Observe real bottom controls, same-quality choice and direct speed setting during the journey')
    parser.add_argument('--verify-quick-quality', action='store_true',
                        help='Also request a different quality and require real advancing frames at the same episode position')
    args = parser.parse_args()
    suites = tuple(dict.fromkeys(args.suite or ('identity', 'signer', 'endpoints')))
    quick_flags = journey_flags(suites, args.verify_quick, args.verify_quick_quality)
    sdk = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk'
    manager = Path(os.environ['ProgramFiles']) / 'Netease/MuMu/nx_main/MuMuManager.exe'
    serial = target(manager)
    adb = [sdk / 'platform-tools/adb.exe', '-s', serial]
    aapt = max((sdk / 'build-tools').glob('*/aapt.exe'), key=lambda p: tuple(map(int, re.findall(r'\d+', p.parent.name))))
    package = 'cn.hongguo.tv.qa.live' + args.abi + '.qa'
    work = ROOT / ('_work/live-' + args.abi)
    base = work / 'build/outputs/apk'
    main_apks = list((base / 'debug').glob('*-qa-debug.apk'))
    need(len(main_apks) == 1, 'Expected one live QA application APK')
    paths = {package: main_apks[0], package + '.test': base / 'androidTest/debug/app-debug-androidTest.apk'}
    hashes = {}
    for pkg, path in paths.items():
        badge = text([aapt, 'dump', 'badging', path])
        tree = text([aapt, 'dump', 'xmltree', path, 'AndroidManifest.xml'])
        need(badge.startswith("package: name='" + pkg + "'") and 'application-debuggable' in badge,
             'Unexpected live QA package')
        if pkg == package:
            with zipfile.ZipFile(path) as archive:
                need(json.loads(archive.read('assets/device.json')) == {'registered': False, 'source': 'unregistered'},
                     'Live QA contains bundled identity')
                abis = {n.split('/')[1] for n in archive.namelist() if n.startswith('lib/') and n.endswith('.so')}
                native_abi = 'armeabi-v7a' if args.abi == 'arm32' else 'arm64-v8a'
                need(abis == {native_abi}, 'Wrong live QA native architecture')
        else:
            need(tree.count('E: instrumentation') == 1 and '"android.test.InstrumentationTestRunner"' in tree
                 and re.search(r'android:targetPackage[^\n]*="' + re.escape(package) + '"', tree),
                 'Wrong live QA runner target')
        hashes[pkg] = hashlib.sha256(path.read_bytes()).hexdigest()

    def ready():
        need(serial == target(manager), 'MuMu 0 transport changed')
        need(text([*adb, 'get-state']) == 'device'
             and text([*adb, 'shell', 'getprop', 'sys.boot_completed']) == '1', 'MuMu 0 is unavailable')

    def verified():
        ready()
        for pkg, digest in hashes.items():
            location = text([*adb, 'shell', 'pm', 'path', pkg])
            need(re.fullmatch(r'package:/data/app/[a-zA-Z0-9_./=~+-]+/base\.apk', location), 'Unexpected installed package path')
            need(text([*adb, 'shell', 'sha256sum', location[8:]]).split()[0] == digest,
                 'Installed live APK changed')

    owner = work / 'owner.json'
    ready()
    if args.install:
        existing = text([*adb, 'shell', 'pm', 'list', 'packages', package]).splitlines()
        if existing:
            need(owner.exists() and json.loads(owner.read_bytes()) == {'kind': 'live-qa-v1', 'package': package},
                 'Refusing to replace an unowned installation')
        else:
            owner.write_text(json.dumps({'kind': 'live-qa-v1', 'package': package}), encoding='utf-8')
        for pkg, path in paths.items():
            ready()
            command = [*adb, 'install', '-r', '-t']
            if pkg == package:
                command.extend(['--abi', native_abi])
            need('Success' in text([*command, path], timeout=120), 'Live QA install failed')
    verified()
    if args.search_query is not None:
        need('journey' in suites and 0 < len(args.search_query) <= 80
             and not any(ord(char) < 0x20 or ord(char) == 0x7f for char in args.search_query),
             'An explicit public title requires a journey suite')
    output = work / ('selected.json' if args.suite else 'results.json')
    report = {'scope': 'real anonymous production adapters on MuMu 0 only', 'target': 'MuMu 0',
              'abi': args.abi, 'apkSha256': hashes, 'userProfilesUsed': False, 'published': False,
              'explicitJourneyQuery': args.search_query is not None,
              'quickSettingsVerificationRequested': args.verify_quick,
              'qualitySwitchVerificationRequested': args.verify_quick_quality,
              'expectedSuites': list(suites), 'suites': [], 'ok': False}
    for suite in suites:
        verified()
        cls = CLASSES[suite]
        path = ROOT / 'app/src/androidTest/java' / (cls.replace('.', '/') + '.java')
        names = re.findall(r'public\s+void\s+(test\w+)\s*\(', path.read_text('utf-8'))
        started = time.monotonic()
        command = [*adb, 'shell', 'am', 'instrument', '-w', '-r', '-e', 'class', cls]
        if suite == 'journey' and args.search_query is not None:
            command.extend(['-e', 'searchQuery', shlex.quote(args.search_query)])
        if suite == 'journey':
            command.extend(quick_flags)
        command.append(package + '.test/android.test.InstrumentationTestRunner')
        result = run(command, timeout=300)
        parsed = parse((result.stdout + result.stderr).decode('utf-8', 'replace'), cls, names)
        parsed.update(suite=suite, seconds=round(time.monotonic() - started, 2), returnCode=result.returncode)
        parsed['ok'] = parsed['ok'] and result.returncode == 0
        report['suites'].append(parsed)
        verified()
        text([*adb, 'shell', 'am', 'force-stop', package])
        report['ok'] = len(report['suites']) == len(suites) and all(x['ok'] for x in report['suites'])
        output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        print(json.dumps(parsed, ensure_ascii=False), flush=True)
        if suite == 'identity' and not parsed['ok']:
            break
    return 0 if report['ok'] else 1


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except Exception as error:
        raise SystemExit(str(error) if isinstance(error, RuntimeError) else type(error).__name__) from None
