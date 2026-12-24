# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tomllib
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def catalog(folder):
    return tomllib.loads((folder / 'gradle/libs.versions.toml').read_text())


class MirPreviewTest(unittest.TestCase):
    def test_consumers_follow_the_producer_coordinates(self):
        producer = catalog(ROOT / 'mir')
        bmaps = catalog(ROOT)
        example = catalog(ROOT / 'mir/examples/preview')
        version = producer['versions']['mirPreview']
        self.assertNotIn('SNAPSHOT', version)
        self.assertEqual(version, bmaps['versions']['mirPreview'])
        self.assertEqual(version, example['versions']['mir'])
        for name in ('mir-core', 'mir-compose'):
            alias = f'preview-{name}'
            dependency = producer['libraries'][alias]
            self.assertEqual(dependency, bmaps['libraries'][alias])
            self.assertEqual('mirPreview', dependency['version']['ref'])
            self.assertEqual(dependency['module'], example['libraries'][name]['module'])
            self.assertEqual('mir', example['libraries'][name]['version']['ref'])

    def test_pull_requests_run_offline_checks_without_invoking_signing(self):
        workflow = (ROOT / '.github/workflows/ci.yml').read_text()
        self.assertIn('test_candidate test_preview_graph test_notices test_rehearsal', workflow)
        self.assertNotIn('prepare_candidate.sh', workflow)
        self.assertNotIn('rehearsal.py', workflow)
