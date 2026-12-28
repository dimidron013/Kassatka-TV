"""Use --build to run the release gate and authorize one exact unsigned APK."""
import argparse
from collections import Counter
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'app'
COMPANION = ROOT / 'volume-boot'
HAS_COMPANION = (COMPANION / 'build.gradle').is_file()
UNSIGNED = APP / 'build/outputs/apk/release/app-release-unsigned.apk'
RECEIPT = APP / 'build/reports/release-gate.json'
CHECKED = APP / 'build/reports/release-run.txt'
TIZEN = ROOT / 'tizen'
SERVERS = [ROOT / 'server' / module for module in ('tv-logs', 'tv-stats')]


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def inputs():
    paths = [ROOT / name for name in ('settings.gradle', 'build.gradle', 'gradle.properties',
             'app/build.gradle', 'tools/check_android.py', 'tools/android-quality.json',
             'tools/android-lint-known.json', 'tools/tests/test_release_gate.py',
             'tools/tests/KeyPressTrackerChecks.java')]
    for module in [APP, COMPANION] if HAS_COMPANION else [APP]:
        for folder in ('main', 'release', 'test', 'testRelease', 'androidTest', 'androidTestRelease'):
            paths.extend(p for p in (module / 'src' / folder).rglob('*') if p.is_file())
    if HAS_COMPANION:
        paths.extend([COMPANION / 'build.gradle', ROOT / 'tools/TvTimerConfig.java',
                      ROOT / 'tools/tests/AlarmTokenGuardChecks.java'])
    for folder, pattern in [('shell', '*.js'), ('tests', '*.cjs')]:
        paths.extend((TIZEN / folder).glob(pattern))
    for module in SERVERS:
        paths.extend(p for p in module.rglob('*') if p.is_file() and p.suffix in ('.go','.mod','.sum','.py','.sql'))
    files = {p.relative_to(ROOT).as_posix(): digest(p) for p in paths}
    return hashlib.sha256(json.dumps(files, sort_keys=True).encode()).hexdigest()


def check_signing_input():
    if not RECEIPT.is_file():
        sys.exit('No verified release. Run python tools/check_android.py --build')
    proof = json.loads(RECEIPT.read_text(encoding='utf-8'))
    if proof != {'inputs': inputs(), 'apk': digest(UNSIGNED)}:
        sys.exit('Release inputs or APK changed. Repeat the full release checks.')
    print(proof['apk'])


def build():
    # Plain report verification never grants permission to sign, even after a failed build.
    RECEIPT.unlink(missing_ok=True)
    CHECKED.unlink(missing_ok=True)
    gradle = os.environ.get('GRADLE_BIN') or shutil.which('gradle')
    if not gradle:
        sys.exit('Install Gradle 8.13 or set GRADLE_BIN')
    args = [gradle, '--no-daemon', '--max-workers=2', '--continue', '-PlocalTvSigning=false']
    if os.environ.get('ROBOLECTRIC_DIR'):
        args += ['--offline', '-ProbolectricDir=' + os.environ['ROBOLECTRIC_DIR']]
    before = inputs()
    run = uuid.uuid4().hex
    env = dict(os.environ, KTV_PYTHON=sys.executable, KTV_CHECK_RUN=run)
    subprocess.run([*args, ':app:assembleRelease'], cwd=ROOT, env=env, check=True)
    if not CHECKED.is_file() or CHECKED.read_text(encoding='ascii') != run:
        sys.exit('Gradle did not complete the release checks in this run')
    if inputs() != before:
        sys.exit('Sources changed during release verification')
    metadata = json.loads(UNSIGNED.with_name('output-metadata.json').read_text(encoding='utf-8'))
    if (metadata.get('applicationId') != 'tv.nature.home' or metadata.get('variantName') != 'release'
            or [e.get('outputFile') for e in metadata.get('elements', [])] != [UNSIGNED.name]):
        sys.exit('Expected a single unsigned tv.nature.home release APK')
    proof = {'inputs': before, 'apk': digest(UNSIGNED)}
    RECEIPT.write_text(json.dumps(proof), encoding='utf-8')
    print('Verified unsigned APK SHA-256', proof['apk'])


def companion_checks():
    if (TIZEN / 'shell').is_dir():
        for script in ('screen', 'i18n', 'stats', 'journal'):
            subprocess.run(['node', '--check', f'shell/{script}.js'], cwd=TIZEN, check=True)
        for test in ('launch-state', 'stats-storage', 'stats', 'journal'):
            subprocess.run(['node', f'tests/{test}.cjs'], cwd=TIZEN, check=True)
    for module in SERVERS:
        if not module.is_dir():
            continue
        env = dict(os.environ, GOWORK='off')
        subprocess.run(['go', 'test', '-mod=readonly', '-skip', '^TestPostgres$', '-count=1', './...'],
                       cwd=module, env=env, check=True)
        subprocess.run([sys.executable, '-B', '-m', 'unittest', 'discover', '-s', 'tests', '-p', '*_test.py'],
                       cwd=module, check=True)


def host_checks():
    src = APP / 'src/main/java/tv/nature/home'
    checks = ROOT / 'tools/tests'
    files = [src / 'KeyPressTracker.java', src / 'WeatherRetryPolicy.java',
             checks / 'KeyPressTrackerChecks.java']
    mains = ['tv.nature.home.KeyPressTrackerChecks']
    if HAS_COMPANION:
        files += [COMPANION / 'src/main/java/tv/nature/volume/boot/AlarmTokenGuard.java',
                  checks / 'AlarmTokenGuardChecks.java']
        mains.append('tv.nature.volume.boot.AlarmTokenGuardChecks')
    with tempfile.TemporaryDirectory() as output:
        jdk = Path(os.environ['JAVA_HOME']) / 'bin' if os.environ.get('JAVA_HOME') else None
        subprocess.run([jdk / 'javac' if jdk else 'javac', '-encoding', 'UTF-8', '-d', output, *files], check=True)
        for main in mains:
            subprocess.run([jdk / 'java' if jdk else 'java', '-cp', output, main], check=True)


def translation_errors():
    res = APP / 'src/main/res'
    def strings(folder):
        return {s.attrib['name']: ''.join(s.itertext()) for f in folder.glob('*.xml')
                for s in ET.parse(f).findall('string') if s.get('translatable') != 'false'}

    def tokens(text):
        # A translator may reorder indexed arguments, but not implicit ones.
        fields = re.findall(r'%%|%(?:\d+\$)?\d*(?:\.\d+)?[sdf]', text)
        return (sorted(re.findall(r'[↑↓]', text)), sorted(f for f in fields if '$' in f),
                [f for f in fields if '$' not in f])

    source = strings(res / 'values')
    languages = 'de en es fr it pl pt tr uk zh-rCN zh-rTW'.split()
    errors = []
    for locale in languages:
        translated = strings(res / ('values-' + locale))
        for key in source.keys() ^ translated.keys():
            errors.append(f'{locale} key mismatch {key}')
        for key, text in translated.items():
            if tokens(text) != tokens(source.get(key, '')) or '�' in text or '⁇' in text:
                errors.append(f'{locale} check formatting and remote keys in {key}')
    print(len(source), 'translatable strings in', 1 + len(languages), 'locales')
    return errors


def lint_key(module, issue):
    # Keep line moves harmless. A different resource or call site must be reviewed
    # even when another occurrence of the same rule disappeared.
    location = issue.find('location')
    file = Path(location.attrib['file'])
    if file.is_absolute():
        file = file.relative_to(module)
    snippet = issue.get('errorLine1') or issue.get('message', '')
    resource = re.search(r'<string\s+name="([^"]+)"', snippet)
    anchor = resource[1] if resource else hashlib.sha256(snippet.strip().encode()).hexdigest()[:16]
    return f"{issue.get('id')} {file.as_posix()} {anchor}"


def lint_errors(module, report, limits, allowed):
    errors = []
    warnings = Counter()
    remaining = Counter(allowed)
    for issue in report.findall('issue'):
        severity = issue.attrib['severity']
        if severity in ('Error','Fatal'):
            errors.append(f'{module.name} lint {severity} {issue.get("id")}')
        elif severity == 'Warning':
            warnings[issue.attrib['id']] += 1
            key = lint_key(module, issue)
            remaining[key] -= 1
            if remaining[key] < 0:
                errors.append(f"New {module.name} lint warning: {key} at line {issue.find('location').get('line')}")
    print(module.name, 'lint warnings', sum(warnings.values()))
    for rule, count in sorted(warnings.items()):
        limit = limits.get(rule, 0)
        if count > limit:
            errors.append(f'{module.name} lint {rule} {count} > {limit}')
    return errors


def verify():
    limits = json.loads((ROOT / 'tools/android-quality.json').read_text(encoding='utf-8'))
    errors = translation_errors()
    suites = (APP / 'build/test-results/testReleaseUnitTest').glob('TEST-*.xml')
    results = Counter()
    for path in suites:
        suite = ET.parse(path).getroot()
        results.update({k: int(suite.attrib[k]) for k in ('tests', 'failures', 'errors', 'skipped')})
    print('Release tests', dict(results))
    if results['tests'] < limits['min_tests'] or any(results[k] for k in ('failures','errors','skipped')):
        errors.append('Incomplete or failed release test suite')
    coverage = ET.parse(APP / 'build/reports/jacoco/releaseCoverage/releaseCoverage.xml')
    exercised = {Path(pkg.get('name')) / file.get('name')
                 for pkg in coverage.findall('package')
                 for file in pkg.findall('sourcefile')
                 if any(c.get('type') == 'LINE' and int(c.get('covered')) > 0
                        for c in file.findall('counter'))}
    java = APP / 'src/main/java'
    sources = {p.relative_to(java) for p in java.rglob('*.java')}
    print(len(sources & exercised), 'of', len(sources), 'app Java files exercised')
    for path in sorted(sources - exercised):
        errors.append(f'No release test coverage for {path}')
    counters = {c.get('type'): c for c in coverage.findall('counter')}
    for kind, floor in limits['coverage_percent'].items():
        c = counters[kind]
        hits = int(c.attrib['covered'])
        total = hits + int(c.attrib['missed'])
        print(f'{kind} {hits}/{total} ({100 * hits / max(total, 1):.2f}%)')
        if not total or 100 * hits < floor * total:
            errors.append(f'{kind} coverage below {floor}%')
    known = json.loads((ROOT / 'tools/android-lint-known.json').read_text(encoding='utf-8'))
    for module in ([APP, COMPANION] if HAS_COMPANION else [APP]):
        report = ET.parse(module / 'build/reports/lint-results-release.xml')
        errors.extend(lint_errors(module, report, limits['lint'][module.name], known[module.name]))
    if errors:
        sys.exit('\n'.join(errors))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument('--build', action='store_true', help='Run Gradle and bind checks to this APK')
    modes.add_argument('--release-checks', action='store_true', help='Gradle pre-packaging step')
    modes.add_argument('--check-signing-input', action='store_true', help='Match source and APK to a verified build')
    args = parser.parse_args()
    if args.build:
        build()
    elif args.check_signing_input:
        check_signing_input()
    else:
        host_checks()
        verify()
        if args.release_checks:
            subprocess.run([sys.executable, '-B', 'tools/tests/test_release_gate.py'], cwd=ROOT, check=True)
            companion_checks()
            if os.environ.get('KTV_CHECK_RUN'):
                CHECKED.write_text(os.environ['KTV_CHECK_RUN'], encoding='ascii')
