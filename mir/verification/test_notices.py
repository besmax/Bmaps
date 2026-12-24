# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

import notices


class NoticeTest(unittest.TestCase):
    def test_notice_is_restored_per_module_and_unrelated_entries_survive(self):
        with tempfile.TemporaryDirectory() as root:
            for name in ('core.jar', 'android.aar', 'core-cinterop-mir.klib'):
                jar = Path(root) / name
                with ZipFile(jar, 'w') as archive:
                    archive.writestr('Test.class', b'test')
                with self.assertRaises(ValueError):
                    notices.verify_notices(jar, 'mir-core')
                notices.package_notices(jar, 'mir-core')
                notices.verify_notices(jar, 'mir-core')
                with ZipFile(jar) as archive:
                    self.assertEqual(archive.read('Test.class'), b'test')

    def test_original_documents_match_when_superproject_is_present(self):
        for filename in notices.TERMS:
            source = notices.MIR.parent / filename
            if (notices.MIR.parent / 'AGENTS.md').exists():
                self.assertEqual(source.read_bytes(), (notices.MIR / filename).read_bytes())
