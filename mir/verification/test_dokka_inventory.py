# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import notices


class DokkaInventoryTest(unittest.TestCase):
    def test_only_api_pages_and_navigation_can_vary(self):
        with tempfile.TemporaryDirectory() as work, patch.object(notices, 'dokka_assets', return_value={}):
            jar = Path(work) / 'mir-compose-1-javadoc.jar'
            for name in ('META-INF/vendor.html', 'ui-kit/new.html', 'scripts/unreviewed.html',
                         'mir-core/../images/font.html', 'unknown.html'):
                with ZipFile(jar, 'w') as archive:
                    archive.writestr('index.html', 'Index')
                    archive.writestr('mir-core/package/api.html', 'Reference')
                    archive.writestr(name, 'Unexpected')
                notices.package_notices(jar, 'mir-compose')
                with self.subTest(name=name), self.assertRaises(ValueError):
                    notices.verify_notices(jar, 'mir-compose')

    def test_dokka_license_and_asset_baseline(self):
        text = (notices.DOKKA / 'NOTICE.txt').read_text()
        self.assertIn('Apache License', text)
        self.assertIn('Version 2.0, January 2004', text)
        inventory = json.loads((notices.DOKKA / 'inventory.json').read_text())
        self.assertEqual('org.jetbrains.dokka:dokka-base:' + inventory['dokka'], inventory['source']['artifact'])
        self.assertRegex(inventory['source']['sha256'], '^[a-f0-9]{64}$')
        self.assertEqual(52, len(inventory['assets']))

    def test_notice_and_catalog_must_match_reviewed_inputs(self):
        inventory = notices.dokka_inventory()
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            (folder / 'NOTICE.txt').write_bytes((notices.DOKKA / 'NOTICE.txt').read_bytes())
            with patch.object(notices, 'DOKKA', folder):
                for key in ('notice', 'dokka'):
                    (folder / 'inventory.json').write_text(json.dumps({**inventory, key: 'different'}))
                    with self.subTest(key=key), self.assertRaises(ValueError):
                        notices.package_notices(folder / 'mir-core-1-javadoc.jar', 'mir-core')

    def test_duplicate_approved_asset_is_rejected(self):
        import hashlib
        approved = {'styles/main.css': hashlib.sha256(b'known').hexdigest()}
        with tempfile.TemporaryDirectory() as work, patch.object(notices, 'dokka_assets', return_value=approved):
            jar = Path(work) / 'mir-core-1-javadoc.jar'
            notices.package_notices(jar, 'mir-core')
            with ZipFile(jar, 'a') as archive:
                archive.writestr('styles/main.css', b'known')
                with self.assertWarns(UserWarning):
                    archive.writestr('styles/main.css', b'known')
            with self.assertRaises(ValueError):
                notices.verify_notices(jar, 'mir-core')
