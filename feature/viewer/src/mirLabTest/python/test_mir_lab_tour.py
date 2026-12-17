# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from collections import Counter
from pathlib import Path
import re
import unittest
import xml.etree.ElementTree as ET


LAB = Path(__file__).resolve().parents[2] / "mirLab"
SCREEN = LAB / "kotlin/bes/max/bmaps/feature/viewer/lab/MirLab.kt"


def strings(directory):
    entries = {}
    for path in (LAB / "composeResources" / directory).glob("*.xml"):
        for node in ET.parse(path).getroot().findall("string"):
            key = node.attrib["name"]
            if key in entries:
                raise ValueError(f"duplicate {key} in {directory}")
            entries[key] = "".join(node.itertext()).strip()
    return entries


class MirLabTourTest(unittest.TestCase):
    def test_russian_covers_every_default_string_and_preserves_format_arguments(self):
        english, russian = strings("values"), strings("values-ru")
        self.assertTrue(english)
        self.assertEqual(english.keys(), russian.keys())
        for key, translation in russian.items():
            with self.subTest(key=key):
                self.assertTrue(translation)
                arguments = r"%\d+\$[a-zA-Z]"
                self.assertEqual(Counter(re.findall(arguments, english[key])), Counter(re.findall(arguments, translation)))
                if key != "lab_diag_decimal":
                    self.assertRegex(translation, "[А-Яа-яЁё]")

    def test_both_tours_cover_the_bundled_map_controls_limits_and_feedback(self):
        for directory in ("values", "values-ru"):
            with self.subTest(directory=directory):
                text = strings(directory)
                for section in ("start", "single", "split", "examples", "limits", "feedback"):
                    self.assertTrue(text[f"lab_tour_{section}_title"])
                    self.assertTrue(text[f"lab_tour_{section}"])
                self.assertIn("Blue Marble", text["lab_tour_start"])
                self.assertIn("Mir", text["lab_tour_single"])
                for key in ("lab_tour_split", "lab_benchmark_shared"):
                    self.assertIn("Mir", text[key])
                    self.assertIn("Compose", text[key])
                for mode in ("native", "hybrid", "compose"):
                    self.assertTrue(text[f"lab_mode_{mode}"])
                self.assertIn("Mir", text["lab_pane_mode"])
                self.assertIn("%1$s", text["lab_pane_mode"])
                self.assertNotEqual(text["lab_cluster_error"], text["lab_error"])
                self.assertIn("FPS", text["lab_tour_limits"])
                self.assertIn("?", text["lab_tour_feedback"])

    def test_help_is_available_before_a_session_and_dialog_can_scroll_and_close(self):
        source = SCREEN.read_text()
        screen = source.split("fun MirLabScreen(", 1)[1].split("\n@Composable", 1)[0]
        self.assertIn("Res.string.lab_help", screen.split("val session = current", 1)[0])
        self.assertRegex(screen, r"if\s*\(showTour\)\s*LabTour\b")
        dialog = source.split("private fun LabTour(", 1)[1].split("\n@Composable", 1)[0]
        for control in ("AlertDialog(", "onDismissRequest", "verticalScroll(", "Res.string.lab_done"):
            self.assertIn(control, dialog)
        for section in ("start", "single", "split", "examples", "limits", "feedback"):
            self.assertRegex(dialog, rf"Res\.string\.lab_tour_{section}\b")
