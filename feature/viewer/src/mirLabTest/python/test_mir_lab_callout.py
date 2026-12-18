# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Drawing a callout must never invoke its dismissal handler."""
from pathlib import Path
import unittest


class LabCalloutTest(unittest.TestCase):
    def test_only_the_close_button_can_dismiss_during_callout_composition(self):
        path = Path(__file__).resolve().parents[2] / "mirLab/kotlin"
        source = next(path.rglob("MirLabArtwork.kt")).read_text()
        body = source.split("fun LabCallout(", 1)[1].split("@Composable", 1)[0]
        self.assertNotRegex(body, r"\bclose\s*:\s*\(")
        self.assertIn("IconButton(onClick = onDismiss", body)
        self.assertNotIn("onDismiss()", body)
        self.assertIn("this.close()", body)
