# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tempfile
import unittest
from pathlib import Path

import rehearsal


class RehearsalTest(unittest.TestCase):
    def test_manifest_binds_all_paths_and_bytes(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            first = folder / 'library.aar'
            first.write_bytes(b'original')
            files = rehearsal.inventory(folder)
            first.write_bytes(b'changed')
            self.assertNotEqual(files, rehearsal.inventory(folder))
            first.write_bytes(b'original')
            (folder / 'extra').touch()
            self.assertNotEqual(files, rehearsal.inventory(folder))
            (folder / 'escape').symlink_to(first)
            with self.assertRaises(ValueError):
                rehearsal.inventory(folder)

    def test_duplicate_release_fails_closed(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            source, target = root / 'source', root / 'released'
            source.mkdir()
            (source / 'original').touch()
            rehearsal.activate(source, target)
            with self.assertRaises(FileExistsError):
                rehearsal.activate(source, target)
            self.assertTrue((target / 'original').exists())

    def test_interrupted_check_leaves_no_visible_repository(self):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            source, target = root / 'source', root / 'published'
            source.mkdir()
            (source / 'manifest').touch()

            def interrupted(copy):
                self.assertNotEqual(source, copy)
                raise InterruptedError

            with self.assertRaises(InterruptedError):
                rehearsal.activate(source, target, interrupted)
            self.assertFalse(target.exists())
            rehearsal.activate(source, target)
            self.assertTrue((target / 'manifest').exists())
