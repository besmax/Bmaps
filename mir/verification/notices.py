# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Package original permissions and native attribution in a staged copy."""
import hashlib
import json
import tomllib
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

MIR = Path(__file__).resolve().parents[1]
TERMS = ('LICENSE', 'NOTICE', 'COMMERCIAL-LICENSE.md', 'THIRD-PARTY-NOTICES.md')
DOKKA = MIR / 'verification/third-party/dokka'


def dokka_inventory():
    inventory = json.loads((DOKKA / 'inventory.json').read_text())
    catalog = tomllib.loads((MIR / 'gradle/libs.versions.toml').read_text())
    if inventory['dokka'] != catalog['versions']['dokka']:
        raise ValueError('Review frontend licenses for the new Dokka version')
    return inventory


def dokka_assets():
    return dokka_inventory()['assets']


def generated_page(name):
    if name in ('index.html', 'navigation.html'):
        return True
    parts = name.split('/')
    return (len(parts) > 1 and parts[0] in ('mir-core', 'mir-compose') and name.endswith('.html')
            and not any(part in ('', '.', '..') or '\\' in part for part in parts))


def verify_dokka_assets(archive, packaged_notices):
    expected = dokka_assets()
    seen = set()
    for entry in archive.infolist():
        name = entry.filename
        if name in packaged_notices or generated_page(name) or name in (
            'scripts/sourceset_dependencies.js', 'scripts/pages.json', 'package-list'
        ):
            continue
        if name in seen or name not in expected or hashlib.sha256(archive.read(entry)).hexdigest() != expected[name]:
            raise ValueError(f'Unreviewed Dokka asset: {name}')
        seen.add(name)
    if seen != set(expected):
        raise ValueError(f'Missing Dokka assets: {sorted(set(expected) - seen)}')


def notices(path, module):
    prefix = {'.aar': 'assets', '.klib': 'default/resources'}.get(path.suffix, 'META-INF')
    for name in TERMS:
        yield f'{prefix}/{module}/{name}', (MIR / name).read_bytes()
    if path.name.endswith('-javadoc.jar'):
        notice = (DOKKA / 'NOTICE.txt').read_bytes()
        if hashlib.sha256(notice).hexdigest() != dokka_inventory()['notice']:
            raise ValueError('Dokka notices differ from the reviewed inventory')
        yield 'META-INF/mir/third-party/dokka/NOTICE.txt', notice
    if module == 'mir-android-native' and path.suffix == '.aar':
        catalog = tomllib.loads((MIR / 'gradle/libs.versions.toml').read_text())
        runtime = (MIR / 'verification/third-party/android-runtime.txt').read_bytes()
        if (catalog['versions']['android-ndk'] != '28.2.13676358' or
                hashlib.sha256(runtime).hexdigest() != '696bdcfbff09bd6d3f1db993a6688cb078813d7dacff46985fac89daf967f45c'):
            raise ValueError('Review Android runtime notices for the pinned NDK')
        yield f'{prefix}/{module}/android-runtime.txt', runtime
    if module == 'mir-android-native' or 'cinterop' in path.name:
        yield f'{prefix}/{module}/bgfx.lock.json', (MIR / 'deps/bgfx.lock.json').read_bytes()
        directory = MIR / 'sample-assets/third-party/bgfx'
        locked = json.loads((MIR / 'deps/bgfx.lock.json').read_text())['notices']
        if not locked or set(locked) != {p.name for p in directory.glob('*.txt')}:
            raise ValueError('The notice inventory differs from the graphics lock')
        for source in sorted(directory.glob('*.txt')):
            if not source.read_bytes().strip():
                raise ValueError(f'Empty notice {source}')
            yield f'{prefix}/mir/third-party/bgfx/{source.name}', source.read_bytes()


def package_notices(path, module):
    with ZipFile(path, 'a') as archive:
        for name, data in notices(path, module):
            if name in archive.namelist():
                if archive.read(name) != data:
                    raise ValueError(f'Unexpected rights statement in {path}: {name}')
            else:
                archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)


def verify_notices(path, module):
    with ZipFile(path) as archive:
        if path.name.endswith('-javadoc.jar'):
            verify_dokka_assets(archive, {name for name, _ in notices(path, module)})
        for name, data in notices(path, module):
            if archive.namelist().count(name) != 1 or archive.read(name) != data:
                raise ValueError(f'Invalid rights statement in {path}: {name}')
