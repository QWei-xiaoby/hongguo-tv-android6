"""Compile and run only pure history contracts using existing local JVM dependencies.

No application, signer, account profile, Android device or network is started.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCES = (
    'app/src/main/java/cn/hongguo/tv/cache/WatchRecord.java',
    'app/src/main/java/cn/hongguo/tv/account/ProgressContract.java',
    'app/src/test/java/cn/hongguo/tv/account/ProgressContractTest.java',
)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--label', default='final')
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', args.label):
        parser.error('Expected a simple evidence label')
    cache = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle'))) / 'caches/modules-2/files-2.1'
    jars = []
    for location in ('junit/junit/4.13.2', 'org.hamcrest/hamcrest-core/1.3', 'org.json/json/20240303'):
        matches = sorted((cache / location).glob('*/*.jar'))
        if not matches:
            raise SystemExit('Existing test dependency missing: ' + location)
        jars.append(matches[0])
    java_home = Path(os.environ.get('JAVA_HOME', r'C:\Program Files\Microsoft\jdk-11.0.31.11-hotspot'))
    javac = java_home / 'bin/javac.exe'
    java = java_home / 'bin/java.exe'
    if not javac.is_file() or not java.is_file():
        raise SystemExit('Existing JDK 11 installation unavailable')
    out = ROOT / '_work/continuation-history-offline'
    out.mkdir(parents=True, exist_ok=True)
    classes = out / 'classes'
    classes.mkdir(exist_ok=True)
    cp = os.pathsep.join(map(str, jars))
    commands = (
        [str(javac), '-encoding', 'UTF-8', '-cp', cp, '-d', str(classes), *[str(ROOT / name) for name in SOURCES]],
        [str(java), '-cp', str(classes) + os.pathsep + cp, 'org.junit.runner.JUnitCore',
         'cn.hongguo.tv.account.ProgressContractTest'],
    )
    outputs = []
    result = None
    for command in commands:
        result = subprocess.run(command, cwd=ROOT, capture_output=True, text=True, encoding='utf-8',
                                errors='replace', timeout=40)
        outputs.append(result.stdout + result.stderr)
        if result.returncode:
            break
    log = '\n'.join(outputs)
    (out / (args.label + '.log')).write_text(log, encoding='utf-8')
    success = re.search(r'OK \((\d+) tests?\)', log)
    failures = re.search(r'Tests run:\s*(\d+),\s*Failures:\s*(\d+)', log)
    summary = {
        'passed': result.returncode == 0 and bool(success),
        'tests': int(success.group(1)) if success else int(failures.group(1)) if failures else 0,
        'failures': int(failures.group(2)) if failures else 0,
        'exitCode': result.returncode,
        'scope': 'pure JVM history contracts; no device, application startup or network',
        'sources': {name: hashlib.sha256((ROOT / name).read_bytes()).hexdigest() for name in SOURCES},
    }
    (out / (args.label + '.json')).write_text(json.dumps(summary, indent=2), encoding='utf-8')
    print(log, end='')
    print(json.dumps(summary))
    return 0 if summary['passed'] else 1


if __name__ == '__main__':
    sys.exit(main())
