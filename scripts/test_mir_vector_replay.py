# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import csv
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from mir_vector_replay import summarize, timing


ROOT = Path(__file__).resolve().parents[1]
EVENTS = """INSTRUMENTATION_RESULT: end0=100000000
INSTRUMENTATION_RESULT: end1=800000000
INSTRUMENTATION_RESULT: start0=10000000
INSTRUMENTATION_RESULT: start1=700000000
INSTRUMENTATION_CODE: -1
"""


def dump(*timestamps, period=16666666):
    return str(period) + "\n" + "".join(f"1 {timestamp} 2\n" for timestamp in timestamps)


class VectorReplayTest(unittest.TestCase):
    def test_phone_flicks_vary_speed_reverse_and_allow_recovery(self):
        fixture = json.loads((ROOT / "benchmarks/mir/vector/flicks.json").read_text())
        self.assertEqual([1080, 2376], fixture["surface_px"])
        flicks = fixture["flicks"]
        directions = set()
        for flick in flicks:
            points = flick["points_ms_x_y"]
            self.assertEqual(0, points[0][0])
            self.assertTrue(80 <= points[-1][0] <= 350)
            speeds = []
            for (t, x, y), (u, a, b) in zip(points, points[1:]):
                self.assertTrue(t < u)
                self.assertTrue(0 < x < 1080 and 0 < y < 2376)
                self.assertTrue(0 < a < 1080 and 0 < b < 2376)
                speeds.append(((a - x)**2 + (b - y)**2)**0.5 / (u - t))
            self.assertGreater(max(speeds), min(speeds) * 2)
            directions.add(points[-1][1] > points[0][1])
        self.assertEqual({False, True}, directions)
        self.assertLess(min(f["pause_ms"] for f in flicks), 150)
        self.assertGreaterEqual(flicks[-1]["pause_ms"], 1500)

    def test_overlapping_dumps_use_actual_presentations_and_pool_only_within_gestures(self):
        pacing = dump(1, 0, 10000000, 20000000, 30000000, 9223372036854775807)
        pacing += "\n" + dump(30000000, 100000000, 500000000, 730000000)
        pacing += "\n" + dump(700000000, 730000000, 760000000, 800000000, 810000000)
        report = summarize(EVENTS, pacing)
        self.assertEqual(16666666, report["refresh_period_ns"])
        self.assertEqual(3, report["snapshot_count"])
        self.assertEqual([10000000, 20000000, 30000000, 100000000],
                         report["gestures"][0]["presentations_ns"])
        self.assertEqual([700000000, 730000000, 760000000, 800000000],
                         report["gestures"][1]["presentations_ns"])
        pooled = report["pooled"]
        self.assertEqual(8, pooled["presentation_count"])
        self.assertEqual(6, pooled["interval_count"])
        self.assertEqual(190000000, pooled["duration_ns"])
        self.assertAlmostEqual(8 / 0.19, pooled["presentations_per_second"])
        self.assertEqual(30000000, pooled["p50_ns"])
        self.assertEqual(70000000, pooled["p95_ns"])
        self.assertEqual(70000000, pooled["p99_ns"])
        self.assertEqual(70000000, pooled["max_interval_ns"])
        self.assertEqual(4, pooled["intervals_over_25ms"])
        self.assertEqual([], report["snapshot_gaps"])

    def test_nearest_rank_and_strict_threshold(self):
        times = [10000000]
        for interval in [1000000] * 19 + [25000000, 26000000]:
            times.append(times[-1] + interval)
        report = summarize(EVENTS, dump(*times))
        stats = report["gestures"][0]
        self.assertEqual(21, stats["interval_count"])
        self.assertEqual(1000000, stats["p50_ns"])
        self.assertEqual(25000000, stats["p95_ns"])
        self.assertEqual(26000000, stats["p99_ns"])
        self.assertEqual(1, stats["intervals_over_25ms"])

    def test_empty_and_single_presentation_windows_do_not_invent_intervals(self):
        report = summarize(EVENTS, dump(0, 20000000, 9223372036854775807))
        self.assertEqual([1, 0], [item["presentation_count"] for item in report["gestures"]])
        for stats in [*report["gestures"], report["pooled"]]:
            self.assertEqual(0, stats["interval_count"])
            self.assertIsNone(stats["p50_ns"])
            self.assertIsNone(stats["p95_ns"])
            self.assertIsNone(stats["p99_ns"])
            self.assertIsNone(stats["max_interval_ns"])

    def test_disjoint_snapshots_flag_possible_missing_history(self):
        report = summarize(EVENTS, dump(10000000, 20000000) + dump(30000000))
        self.assertEqual([[0, 1]], report["snapshot_gaps"])

    def test_placeholder_dump_cannot_hide_a_gap_in_presentation_history(self):
        report = summarize(EVENTS, dump(10000000) + dump(0) + dump(30000000))
        self.assertEqual([[0, 2]], report["snapshot_gaps"])

    def test_intervals_must_be_observed_in_one_dump(self):
        report = summarize(EVENTS, dump(10000000, 20000000) + dump(90000000, 100000000))
        for stats in (report["gestures"][0], report["pooled"]):
            self.assertEqual(2, stats["interval_count"])
            self.assertEqual(10000000, stats["max_interval_ns"])
            self.assertEqual(0, stats["intervals_over_25ms"])

    def test_cleared_history_is_flagged_even_without_a_later_dump(self):
        report = summarize(EVENTS, dump(0) + dump(10000000) + dump(0))
        self.assertEqual([2], report["history_resets"])

    def test_invalid_or_incomplete_events_are_rejected(self):
        for invalid in (
            EVENTS.replace("INSTRUMENTATION_RESULT: end1=800000000\n", ""),
            EVENTS.replace("start1=700000000", "start1=50000000"),
            EVENTS.replace("end0=100000000", "end0=10000000"),
            EVENTS.replace("start0=10000000", "start0=bad"),
            EVENTS.replace("end1=800000000", "end2=800000000").replace("start1=", "start2="),
            EVENTS + "INSTRUMENTATION_RESULT: start0=10000000\n",
            EVENTS.replace("INSTRUMENTATION_CODE: -1", "INSTRUMENTATION_CODE: 0"),
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                summarize(invalid, dump(10000000))

    def test_invalid_pacing_is_rejected(self):
        for invalid in ("", "1 10000000 2\n", "0\n1 10000000 2\n",
                        "16666666\n1 bad 2\n", "16666666\n",
                        dump(1) + dump(1, period=8333333)):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                summarize(EVENTS, invalid)

    def test_frozen_captures_reproduce_historical_results(self):
        fixtures = ROOT / "benchmarks/mir/vector"
        captures = json.loads((fixtures / "historical-captures.json").read_text())["runs"]
        historical = json.loads((fixtures / "historical-results.json").read_text())
        self.assertIs(historical["matched_comparison_eligible"], False)
        expected_counts = {"high": (470, 466, 66524375, 4), "economy": (469, 465, 33262343, 2)}
        for mode, counts in expected_counts.items():
            with self.subTest(mode=mode):
                inputs = {kind: "".join(lines) for kind, lines in captures[mode].items()}
                actual = summarize(inputs["events"], inputs["pacing"])
                report = historical["runs"][mode]
                self.assertEqual(actual, {key: value for key, value in report.items() if key != "inputs"})
                for kind, source in report["inputs"].items():
                    self.assertEqual(source["sha256"], hashlib.sha256(inputs[kind].encode()).hexdigest())
                pooled = actual["pooled"]
                self.assertEqual(counts, (pooled["presentation_count"], pooled["interval_count"],
                                          pooled["max_interval_ns"], pooled["intervals_over_25ms"]))

    def test_capture_matrices_and_per_gesture_intervals(self):
        root = ROOT / "benchmarks/mir/vector/20261219"
        poses = {}
        full = ["small", "dense", "sparse", "edge"]
        for name, scenes, count in (("runs", full, 4), ("bursts", ["dense"], 5), ("honor", full, 4)):
            evidence = json.loads((root / (name + ".json")).read_text())
            expected = {f"{scene}-{economy}-{gpu}-{trial}-{cache}" for scene in scenes
                        for economy in (0, 1) for gpu in (0, 1) for trial in (1, 2, 3)
                        for cache in ("cold", "warm")}
            self.assertEqual(expected, set(evidence))
            with (root / (name + ".csv")).open() as source:
                rows = list(csv.DictReader(source))
            self.assertCountEqual(expected, [row["key"] for row in rows])
            for row in rows:
                key = row["key"]
                scene = key.split("-")[0]
                pose = row["x"], row["y"], row["scale"]
                self.assertEqual(poses.setdefault((name == "honor", scene), pose), pose)
                self.assertEqual(16666666, int(row["periodNs"]))
                self.assertEqual(count, len(evidence[key]))
                previous = presentations = duration = 0
                intervals = []
                for start, end, first, gaps in evidence[key]:
                    self.assertTrue(previous < start < end)
                    previous = end
                    duration += end - start
                    if first is None:
                        self.assertEqual([], gaps)
                        continue
                    self.assertTrue(all(gap > 0 for gap in gaps))
                    self.assertTrue(start <= first <= first + sum(gaps) <= end)
                    presentations += 1 + len(gaps)
                    intervals.extend(gaps)
                for field, value in timing(duration, presentations, intervals).items():
                    self.assertEqual(str(value), row[field], (key, field))

    def test_offline_snapshot_matches_all_scene_addresses(self):
        root = ROOT / "benchmarks/mir/vector"
        scenes = json.loads((root / "scenes.json").read_text())["scenes"]
        payloads = {}
        for scene in scenes:
            name = "dense" if scene["id"] == "edge" else scene["id"]
            manifest = root / "20261219" / (name + ".txt")
            expected = [(level["z"], x, y) for level in scene["xyz_tiles"]
                        for x in range(level["min_x"], level["max_x"] + 1)
                        for y in range(level["min_y"], level["max_y"] + 1)]
            actual = []
            for line in manifest.read_text().splitlines():
                z, x, y, size, digest = line.split()
                address = int(z), int(x), int(y)
                actual.append(address)
                self.assertGreater(int(size), 0)
                self.assertRegex(digest, r"^[0-9a-f]{64}$")
                self.assertEqual(payloads.setdefault(address, (size, digest)), (size, digest))
            self.assertEqual(expected, actual)
        self.assertEqual(248, len(payloads))

    def test_scene_rectangles_and_pinch_source_are_frozen(self):
        fixture = json.loads((ROOT / "benchmarks/mir/vector/scenes.json").read_text())
        gesture = fixture["gesture"]
        self.assertEqual(hashlib.sha256("".join(gesture["source_java"]).encode()).hexdigest(),
                         gesture["source_sha256"])
        self.assertEqual([[200, 390], [390, 200], [200, 390], [390, 200]], gesture["radii_px"])
        self.assertEqual(126, gesture["duration_ms"] // gesture["move_step_ms"])
        scenes = {scene["id"]: scene for scene in fixture["scenes"]}
        self.assertEqual({"small", "dense", "sparse", "edge"}, scenes.keys())
        self.assertEqual(scenes["dense"]["xyz_tiles"], scenes["edge"]["xyz_tiles"])
        for scene in scenes.values():
            levels = scene["xyz_tiles"]
            self.assertEqual(list(range(9, 15)), [level["z"] for level in levels])
            self.assertEqual(scene["total_tiles"], sum(level["tile_count"] for level in levels))
            for parent, child in zip(levels, levels[1:]):
                for coordinate in ("min_x", "min_y", "max_x", "max_y"):
                    self.assertEqual(child[coordinate] // 2, parent[coordinate])

    def test_cli_writes_json_with_input_fingerprints_and_rejects_bad_input(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            events = directory / "events.txt"
            pacing = directory / "pacing.txt"
            output = directory / "report.json"
            events.write_text(EVENTS, encoding="utf-8")
            pacing.write_text(dump(10000000, 20000000), encoding="utf-8")
            command = [sys.executable, "-B", str(ROOT / "scripts/mir_vector_replay.py"),
                       "--events", str(events), "--pacing", str(pacing), "--output", str(output)]
            result = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            report = json.loads(output.read_text(encoding="utf-8"))
            self.assertEqual(hashlib.sha256(events.read_bytes()).hexdigest(),
                             report["inputs"]["events"]["sha256"])
            self.assertEqual(hashlib.sha256(pacing.read_bytes()).hexdigest(),
                             report["inputs"]["pacing"]["sha256"])
            pacing.write_text("invalid", encoding="utf-8")
            result = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(2, result.returncode, result.stderr)
            self.assertEqual(report, json.loads(output.read_text(encoding="utf-8")))


if __name__ == "__main__":
    unittest.main()
