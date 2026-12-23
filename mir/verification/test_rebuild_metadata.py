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


class MetadataTest(unittest.TestCase):
    def test_change_outside_native_archives(self):
        with tempfile.TemporaryDirectory() as work:
            a, b = [Path(work) / name for name in ('one', 'two')]
            for root in (a, b):
                root.mkdir()
                for name in ('lib.aar', 'lib.klib'):
                    with ZipFile(root / name, 'w') as archive:
                        archive.writestr(ZipInfo('LICENSE'), b'identical')
                (root / 'lib.module').write_text(root.name)
            with self.assertRaisesRegex(ValueError, 'lib.module'):
                compare(a, b)
