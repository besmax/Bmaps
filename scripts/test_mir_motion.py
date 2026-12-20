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

    def test_inertia_trial_keeps_all_swipes_including_boundary_stops(self):
        path = Path(__file__).resolve().parents[1] / "benchmarks/mir/motion/honor-inertia-20261220.csv"
        with path.open() as stream:
            rows = list(csv.DictReader(stream))
        expected = product(("current", "candidate"), (1, 2), (-320, 320),
                           ((320, 160), (800, 0), (320, 0), (160, 0), (80, 0)))
        self.assertCountEqual(expected, [
            (r["profile"], int(r["block"]), int(r["dx"]), (int(r["durationMs"]), int(r["holdMs"])))
            for r in rows
        ])
        for row in rows:
            extra = float(row["extraPx"])
            self.assertTrue(-320 < extra <= 1480)
            self.assertEqual("edge" if extra == 1480 else "free", row["stop"])

    def test_release_replay_includes_touch_reversal_and_pinch(self):
        path = Path(__file__).resolve().parents[1] / "benchmarks/mir/motion/honor-release-20261220.csv"
        with path.open() as stream:
            rows = list(csv.DictReader(stream))
        self.assertCountEqual(product(("before", "after"), range(12)),
                              [(r["profile"], int(r["case"])) for r in rows])
        for r in rows:
            self.assertGreater(int(r["upMs"]), 0)
            if r["profile"] == "after":
                self.assertGreater(float(r["speedPxS"]) * int(r["dx"]), 0)
                if r["mode"] == "reverse":
                    self.assertLess(float(r["secondSpeedPxS"]), 0)
                elif r["mode"] in ("tap", "pinch"):
                    self.assertLess(abs(float(r["driftPx"])), 1)
                    self.assertAlmostEqual(float(r["zoomRatio"]), 2 if r["mode"] == "pinch" else 1, places=3)

    def test_worker_trial_covers_balanced_blocks(self):
        for device in ("honor", "cph2645"):
            with self.subTest(device=device):
                self.check_workers(device)

    def check_workers(self, device):
        path = Path(__file__).resolve().parents[1] / f"benchmarks/mir/motion/{device}-workers-20261220.csv"
        with path.open() as stream:
            rows = list(csv.DictReader(stream))
        for key in ("block", "position"):
            self.assertCountEqual(product(("pan", "zoom"), range(1, 5), (2, 4, 8, 12)),
                                  [(r["gesture"], int(r[key]), int(r["limit"])) for r in rows])
        for r in rows:
            self.assertTrue(0 < int(r["peak"]) <= int(r["limit"]))
            self.assertGreater(float(r["settledMs"]), 0)
            self.assertGreater(int(r["frames"]), int(r["over25ms"]))
            self.assertTrue(0 < float(r["firstPaintEndMs"]) <= float(r["settledMs"]))
            self.assertTrue(0 < int(r["movingPeak"]) <= int(r["limit"]))
            if r["gesture"] == "zoom":
                self.assertEqual(12, int(r["movingPaints"]))
                self.assertGreater(float(r["movingPaintSpanMs"]), 0)
            if device == "cph2645":
                self.assertEqual(8333333, int(r["periodNs"]))
                self.assertLessEqual(int(r["over25ms"]), int(r["over12_5ms"]))
                self.assertLess(int(r["over12_5ms"]), int(r["frames"]))
                self.assertTrue(0 <= float(r["firstFrameMs"]) < float(r["lastFrameMs"]) < 700)
