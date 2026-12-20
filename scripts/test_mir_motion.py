# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


import csv
from itertools import product
from pathlib import Path
import unittest


class MotionBaselineTest(unittest.TestCase):
    def test_horizontal_releases_cover_both_directions_and_hold_controls(self):
        path = Path(__file__).resolve().parents[1] / "benchmarks/mir/motion/honor-20261220.csv"
        with path.open() as stream:
            rows = list(csv.DictReader(stream))
        expected = product(("Bmaps", "Yandex"), (2, 3), (-320, 320),
                           ((320, 160), (800, 0), (320, 0), (160, 0), (80, 0)))
        self.assertCountEqual(expected, [
            (r["app"], int(r["trial"]), int(r["dx"]), (int(r["durationMs"]), int(r["holdMs"])))
            for r in rows
        ])
        for row in rows:
            self.assertEqual(320000, int(row["nominalPxS"]) * int(row["durationMs"]))
            self.assertAlmostEqual(float(row["distancePx"]) - 320, float(row["extraPx"]), places=1)
            self.assertTrue(0 < float(row["minMatch"]) <= 1)
            if int(row["holdMs"]):
                self.assertLess(abs(float(row["extraPx"])), 10)
