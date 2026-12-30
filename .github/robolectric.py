"""Prepare only the pinned Android runtime JARs, outside the Gradle dependency cache."""
import hashlib
from pathlib import Path
import subprocess
import sys
import time


# Robolectric 4.14.1 uses API 35 for framework resources even with targetSdk 34.
RUNTIMES = {
    '8.0.0_r4-robolectric-r1-i7': '712196356bf61fbcb186f41135c33e6d3416be31543d7be120a33bc898cc1208',
    '8.1.0-robolectric-4611349-i7': '9aa87154e4b464edd7bd4f7f8870402599a2d90c14c660ed6907d42c7410e05f',
    '9-robolectric-4913185-2-i7': 'dbb1c88987b54cef3132695a1b4d2f4851ba06286a6fa7d15772f98fd1f0cdf7',
    '11-robolectric-6757853-i7': '7f4accae465a47e75e7591877b98e71fb982a908cffc4ba4b3ca0319cb6a0a10',
    '14-robolectric-10818077-i7': '3fdac2d463f431c6b8d83b9d0ca739e795de75fffedee648c6761bd4bd864701',
    '15-robolectric-12650502-i7': '33c2d7cc4186d4605269d5d411fa1818972c5b30a9f70bfbbd3d430b076af52f',
}
REPOSITORIES = (
    'https://maven-central.storage-download.googleapis.com/maven2',
    'https://repo.maven.apache.org/maven2',
)


def valid(path, expected):
    if path.is_symlink() or not path.is_file():
        return False
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(chunk)
    return digest.hexdigest() == expected


def download(version, target, expected):
    part = target.with_suffix('.part')
    try:
        for delay in (0, 10):
            if delay:
                time.sleep(delay)
            for base in REPOSITORIES:
                url = f'{base}/org/robolectric/android-all-instrumented/{version}/{target.name}'
                print(f'Fetching {url}', flush=True)
                part.unlink(missing_ok=True)
                result = subprocess.run([
                    'curl', '--disable', '--fail', '--silent', '--show-error',
                    '--connect-timeout', '12', '--max-time', '150', '--output', str(part), url,
                ])
                if result.returncode:
                    continue
                if valid(part, expected):
                    part.replace(target)
                    return
                print(f'SHA-256 mismatch for {target.name} from {base}', flush=True)
        raise SystemExit(f'Could not obtain a verified {target.name}')
    finally:
        part.unlink(missing_ok=True)


def prepare(directory):
    directory.mkdir(parents=True, exist_ok=True)
    hits = 0
    for version, expected in RUNTIMES.items():
        target = directory / f'android-all-instrumented-{version}.jar'
        if valid(target, expected):
            hits += 1
        else:
            download(version, target, expected)
    print(f'Robolectric verified {len(RUNTIMES)} JARs, reused {hits}, fetched {len(RUNTIMES) - hits}')


if __name__ == '__main__':
    prepare(Path(sys.argv[1]))
