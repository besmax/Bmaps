# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

import candidate


class CandidateTest(unittest.TestCase):
    def test_missing_publication_rejected(self):
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(ValueError):
                candidate.validate(Path(root))

    def test_stale_graph_is_rejected(self):
        with self.assertRaises(ValueError):
            candidate.check_dependency({'group': 'bes.max.mir', 'module': 'mir-core'})
        with self.assertRaises(ValueError):
            candidate.check_dependency({'group': candidate.GROUP, 'module': 'mir-core',
                                        'version': {'requires': '0.1.0-SNAPSHOT'}})
