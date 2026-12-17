# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]


class MirBoundaryTest(unittest.TestCase):
    def test_kotlin_modules_do_not_import_host_code(self):
        for module in ("mir-core", "mir-compose"):
            for path in (ROOT / "mir" / module / "src").rglob("*.kt"):
                self.assertNotRegex(path.read_text(), r"(?m)^(?:import|package) bes\.max\.bmaps\b", str(path))

    def test_release_baseline_is_recorded(self):
        status = (ROOT / "docs/5_IMPLEMENTATION_PLAN.md").read_text()
        self.assertIn("2d55b9e", status)
