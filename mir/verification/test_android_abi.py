# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import tempfile
import unittest

from android_abi import compare


class AndroidAbiTest(unittest.TestCase):
    def test_removed_overload_is_reported_even_when_method_name_remains(self):
        with tempfile.TemporaryDirectory() as root:
            baseline = Path(root) / "bindings.api"
            baseline.write_text("resize(int);\nresize(long);\n")
            with self.assertRaisesRegex(ValueError, "resize\\(long\\)"):
                compare(baseline, "resize(int);\n")
            compare(baseline, "resize(int);\nresize(long);\n")
