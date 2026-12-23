# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile, ZipInfo

from rebuild import compare


class RebuildTest(unittest.TestCase):
    def test_native_payloads(self):
        with tempfile.TemporaryDirectory() as work:
            a, b = [Path(work) / name for name in ('first', 'second')]
            for root in (a, b):
                root.mkdir()
                with ZipFile(root / 'core.klib', 'w') as archive:
                    archive.writestr(ZipInfo('default/ir/strings.knt'), b'plane')
                with ZipFile(root / 'native.aar', 'w') as archive:
                    archive.writestr(ZipInfo('jni/arm64-v8a/libmir.so'), b'same')
            compare(a, b)
            with ZipFile(b / 'native.aar', 'w') as archive:
                archive.writestr(ZipInfo('jni/arm64-v8a/libmir.so'), b'changed')
            with self.assertRaisesRegex(ValueError, 'libmir.so'):
                compare(a, b)
            (b / 'native.aar').unlink()
            with self.assertRaises(ValueError):
                compare(a, b)
