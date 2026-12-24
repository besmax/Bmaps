# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import notices


class DokkaNoticesTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.jar = Path(work.name) / 'mir-core-1-javadoc.jar'
        self.entry = 'META-INF/mir/third-party/dokka/NOTICE.txt'

    def test_javadoc_carries_independent_permissions(self):
        notices.package_notices(self.jar, 'mir-core')
        with ZipFile(self.jar) as archive:
            self.assertIn(self.entry, archive.namelist())
            text = archive.read(self.entry).decode()
        for term in ('Dokka project', 'JetBrains Mono Project Authors', 'The Inter Project Authors',
                     'SIL OPEN FONT LICENSE', 'Lea Verou', 'Facebook, Inc.', 'Permission is hereby granted'):
            self.assertIn(term, text)
        ordinary = self.jar.with_name('mir-core-1.jar')
        notices.package_notices(ordinary, 'mir-core')
        with ZipFile(ordinary) as archive:
            self.assertNotIn(self.entry, archive.namelist())

    def test_rejects_missing_or_changed_documentation_terms(self):
        with patch.object(notices, 'dokka_assets', return_value={}):
            notices.package_notices(self.jar, 'mir-core')
            notices.verify_notices(self.jar, 'mir-core')
            with ZipFile(self.jar) as archive:
                files = {name: archive.read(name) for name in archive.namelist() if name != self.entry}
            for data in (None, b'partial'):
                with ZipFile(self.jar, 'w') as archive:
                    for name, value in files.items():
                        archive.writestr(name, value)
                    if data:
                        archive.writestr(self.entry, data)
                with self.assertRaises(ValueError):
                    notices.verify_notices(self.jar, 'mir-core')

    def test_unreviewed_assets_cannot_inherit_old_notices(self):
        approved = {'scripts/main.js': hashlib.sha256(b'known').hexdigest()}
        with patch.object(notices, 'dokka_assets', return_value=approved):
            notices.package_notices(self.jar, 'mir-core')
            with self.assertRaises(ValueError):
                notices.verify_notices(self.jar, 'mir-core')
            with ZipFile(self.jar, 'a') as archive:
                archive.writestr('scripts/main.js', b'known')
            notices.verify_notices(self.jar, 'mir-core')
            with ZipFile(self.jar, 'a') as archive:
                archive.writestr('fonts/new.woff2', b'unknown')
            with self.assertRaises(ValueError):
                notices.verify_notices(self.jar, 'mir-core')

    def test_existing_asset_must_match_reviewed_bytes(self):
        approved = {'scripts/main.js': hashlib.sha256(b'known').hexdigest()}
        with patch.object(notices, 'dokka_assets', return_value=approved):
            notices.package_notices(self.jar, 'mir-core')
            with ZipFile(self.jar, 'a') as archive:
                archive.writestr('scripts/main.js', b'changed')
            with self.assertRaises(ValueError):
                notices.verify_notices(self.jar, 'mir-core')

    def test_metadata_folder_cannot_hide_new_assets(self):
        with patch.object(notices, 'dokka_assets', return_value={}):
            notices.package_notices(self.jar, 'mir-core')
            with ZipFile(self.jar, 'a') as archive:
                archive.writestr('META-INF/unreviewed.js', b'changed')
            with self.assertRaises(ValueError):
                notices.verify_notices(self.jar, 'mir-core')
