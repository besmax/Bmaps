# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Stage resolved Mir notices and check the final Bmaps app, IPA or APK."""
import json
import re
import sys
from pathlib import Path
from zipfile import ZipFile


def inventory(source):
    apple = source.suffix == '.klib'
    prefix = 'default/resources/' if apple else 'assets/'
    required = {'LICENSE', 'NOTICE', 'COMMERCIAL-LICENSE.md', 'THIRD-PARTY-NOTICES.md', 'bgfx.lock.json'}
    if not apple:
        required.add('android-runtime.txt')
    with ZipFile(source) as archive:
        names = [name.removeprefix(prefix) for name in archive.namelist()
                 if name.startswith(prefix) and not name.endswith('/')]
        module, = {name.split('/')[0] for name in names if name.endswith('/bgfx.lock.json')}
        if module not in ({'mir-core-iosarm64', 'mir-core-iossimulatorarm64'} if apple else {'mir-android-native'}):
            raise ValueError(module)
        graphics = {n for n in names if re.fullmatch(r'mir/third-party/bgfx/[\w.-]+\.txt', n)}
        expected = graphics | {module + '/' + name for name in required}
        locked = json.loads(archive.read(prefix + module + '/bgfx.lock.json')).get('notices')
        if not isinstance(locked, dict) or not locked or graphics != {'mir/third-party/bgfx/' + n for n in locked}:
            raise ValueError(f'Graphics inventory differs from lock in {source}')
        if sorted(names) != sorted(expected):
            raise ValueError(f'Unexpected notice inventory in {source}')
        return {('' if apple else prefix) + n: archive.read(prefix + n) for n in names}


def stage(source, app):
    if source.suffix != '.klib':
        raise ValueError('Expected an Apple interop KLIB')
    expected = inventory(source)
    app = app.resolve()
    for folder in {Path(name).parent for name in expected}:
        directory = app / folder
        if directory.resolve() != directory:
            raise ValueError(f'Unexpected staging symlink: {directory}')
        for previous in directory.glob('*'):
            if previous.is_file() and previous.relative_to(app).as_posix() not in expected:
                previous.unlink()
    for name, data in expected.items():
        target = app / name
        if target.is_symlink():
            raise ValueError(f'Unexpected notice symlink: {target}')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(data)


def verify(source, app):
    expected = inventory(source)

    def check(names, read):
        for name, data in expected.items():
            if names.count(name) != 1 or read(name) != data:
                raise ValueError(f'Missing, duplicate or altered Mir notice: {name}')
        for name in names:
            if name.endswith('/'):
                continue
            if (name not in expected and re.match(
                    r'^(?:assets/)?(?:mir/third-party/bgfx|mir-android-native|mir-core-ios[^/]+)/', name)):
                raise ValueError(f'Unexpected Mir notice: {name}')
            if '/files/third-party/bgfx/' in name or name.endswith('/files/third-party/android-runtime.txt'):
                raise ValueError(f'Redundant Compose notice: {name}')

    if app.is_dir():
        check([p.relative_to(app).as_posix() for p in app.rglob('*') if p.is_file()],
              lambda name: (app / name).read_bytes())
    else:
        with ZipFile(app) as archive:
            prefix = ''
            if source.suffix == '.klib':
                bundle, = {n.split('/')[1] for n in archive.namelist() if re.match(r'Payload/[^/]+\.app/', n)}
                prefix = f'Payload/{bundle}/'
            check([n.removeprefix(prefix) for n in archive.namelist() if n.startswith(prefix)],
                  lambda name: archive.read(prefix + name))


if __name__ == '__main__':
    action, artifact, destination = sys.argv[1:]
    {'stage': stage, 'verify': verify}[action](Path(artifact), Path(destination))
