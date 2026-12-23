# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


import json
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from mir_app_notices import inventory, verify, stage


class AppNoticesTest(unittest.TestCase):
    def test_archive_must_retain_every_notice(self):
        for apple in (True, False):
            with self.subTest(apple=apple), tempfile.TemporaryDirectory() as work:
                source = Path(work) / ('core.klib' if apple else 'native.aar')
                prefix = 'default/resources/' if apple else 'assets/'
                folder = 'mir-core-iosarm64' if apple else 'mir-android-native'
                paths = [folder + '/' + name for name in
                         ('LICENSE', 'NOTICE', 'COMMERCIAL-LICENSE.md', 'THIRD-PARTY-NOTICES.md', 'bgfx.lock.json')]
                if not apple:
                    paths.append(folder + '/android-runtime.txt')
                paths += ['mir/third-party/bgfx/' + str(i) + '.txt' for i in range(12)]
                with ZipFile(source, 'w') as archive:
                    for name in paths:
                        lock = {'notices': {str(i) + '.txt': 'source' for i in range(12)}}
                        archive.writestr(prefix + name, json.dumps(lock) if name.endswith('.json') else b'notice')
                expected = inventory(source)
                app = Path(work) / 'Bmaps.app'
                if apple:
                    stage(source, app)
                    (app / 'mir/third-party/bgfx/stale.txt').write_text('old')
                    (app / 'Info.plist').write_text('preserve')
                    stage(source, app)
                    verify(source, app)
                    self.assertEqual('preserve', (app / 'Info.plist').read_text())
                for change in ('valid', 'altered', 'missing', 'duplicate', 'stale'):
                    package = Path(work) / 'app.zip'
                    with ZipFile(package, 'w') as archive:
                        for index, (key, data) in enumerate(expected.items()):
                            if not index and change == 'missing':
                                continue
                            archive.writestr(('Payload/Bmaps.app/' if apple else '') + key,
                                             b'wrong' if not index and change == 'altered' else data)
                        if change == 'stale':
                            archive.writestr(('Payload/Bmaps.app/' if apple else 'assets/') +
                                             'mir/third-party/bgfx/stale.txt', b'notice')
                        if change == 'duplicate':
                            archive.writestr(('Payload/Bmaps.app/' if apple else 'assets/') +
                                             'composeResources/shell/files/third-party/bgfx/0.txt', b'notice')
                    if change == 'valid':
                        verify(source, package)
                    else:
                        with self.assertRaises(ValueError):
                            verify(source, package)

    def test_graphics_must_match_lock(self):
        with tempfile.TemporaryDirectory() as work:
            source = Path(work) / 'core.klib'
            with ZipFile(source, 'w') as archive:
                for name in ('LICENSE', 'NOTICE', 'COMMERCIAL-LICENSE.md', 'THIRD-PARTY-NOTICES.md', 'bgfx.lock.json'):
                    archive.writestr('default/resources/mir-core-iosarm64/' + name,
                                     '{"notices":{"missing.txt":"source"}}')
                for i in range(12):
                    archive.writestr(f'default/resources/mir/third-party/bgfx/{i}.txt', b'notice')
            with self.assertRaises(ValueError):
                inventory(source)
