#!/usr/bin/env python3
"""Generate one version identity shared by Gradle, the APK and update.json."""
import argparse
import json
import os
import re
from pathlib import Path

# The main repository is private, so its release assets cannot be fetched anonymously. The app
# updates itself from this public mirror instead; update.json and the APK are copied there by
# .github/workflows/android-release.yml.
MIRROR = '7Mrlan/luoshu-release'
RELEASES = f'https://github.com/{MIRROR}/releases'


def make_manifest(source_code, source_name, previous, notes):
    if not re.fullmatch(r'[0-9A-Za-z][0-9A-Za-z.+_-]{0,59}', source_name):
        raise ValueError('Unsafe source version name')
    code = max(source_code, int(previous.get('versionCode', 0)), int(previous.get('reservedVersionCode', 0))) + 1
    if not 0 < code <= 2100000000:
        raise ValueError('Android versionCode limit exceeded')
    name = f'{source_name.split("+build.")[0]}+build.{code}'
    tag = f'v{name}'
    return dict(versionCode=code, versionName=name, releaseUrl=f'{RELEASES}/tag/{tag}',
                downloadUrl=f'{RELEASES}/download/{tag}/Luoshu-{name}-release.apk', changelog=notes)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--previous', type=Path, default=Path('update.json'))
    parser.add_argument('--notes', type=Path, required=True)
    parser.add_argument('--output', type=Path, default=Path('dist'))
    args = parser.parse_args()
    source = Path('app/app/build.gradle.kts').read_text()
    code = int(re.search(r'versionCode\s*=[^\n]*?(\d+)\s*$', source, re.M)[1])
    name = re.search(r'versionName\s*=[^\n]*"([^"]+)"\s*$', source, re.M)[1]
    previous = json.loads(args.previous.read_text()) if args.previous.exists() else {}
    update = make_manifest(code, name, previous, args.notes.read_text())
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'update.json').write_text(json.dumps(update, ensure_ascii=False, indent=2) + '\n')
    outputs = dict(code=update['versionCode'], version=update['versionName'],
                   tag=f"v{update['versionName']}", apk=f"Luoshu-{update['versionName']}-release.apk")
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a') as stream:
            stream.writelines(f'{key}={value}\n' for key, value in outputs.items())
    print(json.dumps(outputs))


if __name__ == '__main__':
    main()
