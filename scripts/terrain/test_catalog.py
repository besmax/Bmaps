# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import tempfile
import unittest


class CatalogTest(unittest.TestCase):
    def test_only_local_packets_and_no_duplicate_on_update(self):
        from pack import index_scene
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name in ['a.bin','b.bin']:
                (root/name).write_bytes(b'MIR2')
                index_scene(root/name, name[:1].upper())
            index_scene(root/'a.bin', 'First')
            self.assertEqual(['a.bin\tFirst','b.bin\tB'], (root/'catalog.txt').read_text().splitlines())
            with self.assertRaises(ValueError):
                index_scene(root/'a.bin', 'A\nB')
