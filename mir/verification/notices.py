# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Package original permissions and native attribution in a staged copy."""
import json
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

MIR = Path(__file__).resolve().parents[1]
TERMS = ('LICENSE', 'NOTICE', 'COMMERCIAL-LICENSE.md', 'THIRD-PARTY-NOTICES.md')


def notices(path, module):
    prefix = {'.aar': 'assets', '.klib': 'default/resources'}.get(path.suffix, 'META-INF')
    for name in TERMS:
        yield f'{prefix}/{module}/{name}', (MIR / name).read_bytes()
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
        for name, data in notices(path, module):
            if archive.namelist().count(name) != 1 or archive.read(name) != data:
                raise ValueError(f'Invalid rights statement in {path}: {name}')
