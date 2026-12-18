# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import base64
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class TestMirBaseline(unittest.TestCase):
    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        root = Path(workspace.name)
        self.apk = root / "bmaps.apk"
        self.apk.write_bytes(b"synthetic APK contents")
        self.screenshot = root / "offline-map.png"
        self.screenshot.write_bytes(base64.b64decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNwaDg"
            "AAAKEAYEml6crAAAAAElFTkSuQmCC"
        ))
        self.metadata = {"api_level": 35, "emulator": True, "abi": "arm64-v8a",
                         "build_variant": "debug", "surface": "Offline map"}

    def summarize(self, **overrides):
        from mir_baseline import summarize_android_baseline

        inputs = {
            "scenario": "offline-pan",
            "metadata": self.metadata,
            "latency_text": "16666667\n990\t1000\t998\n1001\t1010\t1008\n",
            "meminfo_text": (
                "           Pss  Private\n"
                "         Total    Dirty\n"
                "  TOTAL  45678    12000\n"
                "  TOTAL PSS: 45678  TOTAL RSS: 61234  TOTAL SWAP PSS: 789\n"
            ),
            "apk_path": self.apk,
            "screenshot_path": self.screenshot,
        }
        inputs.update(overrides)
        return summarize_android_baseline(**inputs)

    def test_retains_metadata_and_artifact_evidence_without_claiming_acceptance(self):
        report = self.summarize()
        self.assertEqual("MapComposeMP", report["renderer"])
        self.assertEqual(self.metadata, report["metadata"])
        self.assertEqual("diagnostic_only", report["status"])
        self.assertIs(report["acceptance_eligible"], False)
        for metric in ("input_latency_ns", "overlay_drift_px", "power_mw"):
            with self.subTest(metric=metric):
                self.assertIsNone(report[metric])
        self.assertEqual(45678, report["total_pss_kib"])
        self.assertEqual({
            "size_bytes": 22,
            "sha256": hashlib.sha256(self.apk.read_bytes()).hexdigest(),
        }, report["apk"])
        self.assertEqual({
            "filename": self.screenshot.name,
            "sha256": hashlib.sha256(self.screenshot.read_bytes()).hexdigest(),
        }, report["screenshot"])

    def test_exports_only_increasing_actual_presentations_in_exact_m03_tsv(self):
        report = self.summarize(latency_text=(
            "16666667\n"
            "990\t1000\t998\n"
            "0\t0\t0\n"
            "1001\t9223372036854775807\t1002\n"
            "1001\t1010\t1008\n"
            "1002\t1010\t1009\n"
            "1003\t1005\t1004\n"
            "bad\t1020\t1018\n"
            "1011\t1025\n"
            "1011\t-1\t1018\n"
            "1011\t9223372036854775808\t1018\n"
            "1020\t1040\t1039\n"
            "1041\t1065\t1062\n"
        ))
        self.assertEqual({
            "refresh_period_ns": 16_666_667,
            "sample_count": 12,
            "discarded_count": 8,
            "presentation_count": 4,
            "interval_count": 3,
            "p50_ns": 25,
            "p95_ns": 30,
            "p99_ns": 30,
        }, report["frame_timing"])
        self.assertEqual(
            "MIR-CAPTURE\t1\n"
            "scenario\toffline-pan\n"
            "frame\tf1\t-\t-\t-\t-\t-\t-\t1000\tsurfaceflinger-latency\tmonotonic\n"
            "frame\tf2\t-\t-\t-\t-\t-\t-\t1010\tsurfaceflinger-latency\tmonotonic\n"
            "frame\tf3\t-\t-\t-\t-\t-\t-\t1040\tsurfaceflinger-latency\tmonotonic\n"
            "frame\tf4\t-\t-\t-\t-\t-\t-\t1065\tsurfaceflinger-latency\tmonotonic\n",
            report["capture_tsv"],
        )

    def test_uses_nearest_rank_for_frame_intervals(self):
        actual = 100_000_000
        rows = [f"{actual - 2}\t{actual}\t{actual - 1}"]
        for interval_ms in range(20, 0, -1):
            actual += interval_ms * 1_000_000
            rows.append(f"{actual - 2}\t{actual}\t{actual - 1}")
        report = self.summarize(latency_text="16666667\n" + "\n".join(rows) + "\n")
        timing = report["frame_timing"]
        self.assertEqual(20, timing["interval_count"])
        self.assertEqual((10_000_000, 19_000_000, 20_000_000),
                         (timing["p50_ns"], timing["p95_ns"], timing["p99_ns"]))

    def test_reports_unavailable_percentiles_with_fewer_than_two_presentations(self):
        for rows, count in (("0\t0\t0\n", 0), ("990\t1000\t998\n", 1)):
            with self.subTest(presentations=count):
                timing = self.summarize(latency_text="16666667\n" + rows)["frame_timing"]
                self.assertEqual(count, timing["presentation_count"])
                self.assertEqual(0, timing["interval_count"])
                self.assertEqual((None, None, None),
                                 (timing["p50_ns"], timing["p95_ns"], timing["p99_ns"]))

    def test_marks_api29_unsupported_without_device_evidence(self):
        report = self.summarize(
            scenario="api29", metadata={**self.metadata, "api_level": 29},
            latency_text=None, meminfo_text=None, apk_path=None, screenshot_path=None,
        )
        self.assertEqual("unsupported", report["status"])
        self.assertIs(report["acceptance_eligible"], False)
        self.assertIsNone(report["frame_timing"])
        self.assertEqual(
            "MIR-CAPTURE\t1\nunsupported\tapi29\tBmaps requires Android API 30 or later\n",
            report["capture_tsv"],
        )

    def test_rejects_invalid_refresh_period(self):
        for latency in ("", "0\n", "-1\n", "bad\n", "9223372036854775808\n"):
            with self.subTest(latency=latency), self.assertRaisesRegex(ValueError, "refresh"):
                self.summarize(latency_text=latency)

    def test_rejects_missing_or_invalid_total_pss(self):
        for meminfo in ("TOTAL RSS: 61234\n", "TOTAL PSS: bad\n", "TOTAL PSS: -12\n"):
            with self.subTest(meminfo=meminfo), self.assertRaisesRegex(ValueError, "PSS"):
                self.summarize(meminfo_text=meminfo)

    def test_rejects_scenario_that_can_inject_capture_columns(self):
        with self.assertRaisesRegex(ValueError, "scenario"):
            self.summarize(scenario="offline\tpan")

    def test_bounds_actual_presentations_before_checking_sample_order(self):
        report = self.summarize(
            metadata={**self.metadata, "window_start_ns": 20_000_001_000,
                      "window_end_ns": 20_000_001_025},
            latency_text=(
                "16666667\n"
                "990\t1000\t998\n"
                "20000001010\t20000001026\t20000001024\n"
                "20000000998\t20000001000\t20000000999\n"
                "20000001003\t20000001010\t20000001009\n"
                "20000001025\t20000001025\t20000001026\n"
            ),
        )
        self.assertEqual({
            "refresh_period_ns": 16_666_667,
            "sample_count": 5,
            "discarded_count": 2,
            "presentation_count": 3,
            "interval_count": 2,
            "p50_ns": 10,
            "p95_ns": 15,
            "p99_ns": 15,
        }, report["frame_timing"])
        self.assertEqual(
            ["20000001000", "20000001010", "20000001025"],
            [row.split("\t")[8] for row in report["capture_tsv"].splitlines()[2:]],
        )

    def test_allows_equal_bounds_even_when_no_presentations_match(self):
        for bound, count in ((1000, 1), (1001, 0)):
            with self.subTest(bound=bound):
                report = self.summarize(metadata={
                    **self.metadata, "window_start_ns": bound, "window_end_ns": bound,
                })
                timing = report["frame_timing"]
                self.assertEqual(count, timing["presentation_count"])
                self.assertEqual(0, timing["interval_count"])
                self.assertIsNone(timing["p99_ns"])
                self.assertEqual(2 + count, len(report["capture_tsv"].splitlines()))

    def test_rejects_partial_inverted_or_invalid_windows(self):
        for bounds in (
            {"window_start_ns": 1000},
            {"window_end_ns": 1000},
            {"window_start_ns": 1001, "window_end_ns": 1000},
            {"window_start_ns": None, "window_end_ns": None},
            {"window_start_ns": "1000", "window_end_ns": 1010},
            {"window_start_ns": False, "window_end_ns": 1010},
            {"window_start_ns": -1, "window_end_ns": 1010},
            {"window_start_ns": 1000, "window_end_ns": 2**63},
        ):
            with self.subTest(bounds=bounds), self.assertRaisesRegex(ValueError, "window"):
                self.summarize(metadata={**self.metadata, **bounds})

    def test_round_trips_windowed_report_and_capture_through_cli(self):
        root = self.apk.parent
        metadata = {**self.metadata, "window_start_ns": 1010, "window_end_ns": 1025}
        latency = "16666667\n990 1000 998\n1001 1010 1008\n1011 1025 1023\n"
        meminfo = "TOTAL PSS: 45678  TOTAL RSS: 61234\n"
        for name, content in (("metadata.json", json.dumps(metadata)),
                              ("latency.txt", latency), ("meminfo.txt", meminfo)):
            (root / name).write_text(content, encoding="utf-8")
        output = root / "diagnostic"
        subprocess.run(
            [sys.executable, "-B", str(Path(__file__).with_name("mir_baseline.py")),
             "--metadata", str(root / "metadata.json"), "--scenario", "offline-pan",
             "--latency", str(root / "latency.txt"), "--meminfo", str(root / "meminfo.txt"),
             "--screenshot", str(self.screenshot), "--apk", str(self.apk),
             "--output-dir", str(output)],
            check=True, capture_output=True, text=True,
        )
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        self.assertEqual(metadata, report["metadata"])
        self.assertEqual("diagnostic_only", report["status"])
        self.assertIs(report["acceptance_eligible"], False)
        self.assertEqual(45678, report["total_pss_kib"])
        self.assertEqual(1, report["frame_timing"]["interval_count"])
        self.assertEqual(15, report["frame_timing"]["p99_ns"])
        self.assertEqual("capture.tsv", report["capture_file"])
        self.assertEqual(
            "MIR-CAPTURE\t1\nscenario\toffline-pan\n"
            "frame\tf1\t-\t-\t-\t-\t-\t-\t1010\tsurfaceflinger-latency\tmonotonic\n"
            "frame\tf2\t-\t-\t-\t-\t-\t-\t1025\tsurfaceflinger-latency\tmonotonic\n",
            (output / report["capture_file"]).read_text(encoding="utf-8"),
        )


    def run_diagnostic_cli(self, rows, **metadata_overrides):
        root = self.apk.parent
        metadata = {**self.metadata, **metadata_overrides}
        for name, content in (
            ("metadata.json", json.dumps(metadata)),
            ("latency.txt", "16666667\n" + "".join(rows)),
            ("meminfo.txt", "TOTAL PSS: 45678\n"),
        ):
            (root / name).write_text(content, encoding="utf-8")
        output = root / "diagnostic"
        result = subprocess.run(
            [sys.executable, "-B", str(Path(__file__).with_name("mir_baseline.py")),
             "--metadata", str(root / "metadata.json"), "--scenario", "offline-pan",
             "--latency", str(root / "latency.txt"), "--meminfo", str(root / "meminfo.txt"),
             "--screenshot", str(self.screenshot), "--apk", str(self.apk),
             "--output-dir", str(output)],
            capture_output=True, text=True,
        )
        return result, output

    def test_cli_warns_when_fewer_than_two_presentations_are_accepted(self):
        for count in (0, 1, 2):
            with self.subTest(count=count):
                result, output = self.run_diagnostic_cli(
                    ["990 1000 998\n", "1001 1010 1008\n"],
                    window_start_ns=990, window_end_ns=(999, 1000, 1010)[count],
                )
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual(count < 2, "fewer than two" in result.stderr.lower())
                report = json.loads((output / "report.json").read_text(encoding="utf-8"))
                self.assertEqual(count, report["frame_timing"]["presentation_count"])
                self.assertEqual("diagnostic_only", report["status"])
                self.assertIs(report["acceptance_eligible"], False)
                self.assertTrue((output / "capture.tsv").is_file())

    def test_cli_warns_of_possible_ring_saturation_using_valid_rows_before_filtering(self):
        valid = [f"{actual - 2} {actual} {actual - 1}\n" for actual in range(1000, 1127)]
        for count in (0, 126, 127):
            with self.subTest(valid_rows=count):
                rows = valid[:count] + ["0 0 0\n"] * (127 - count)
                result, output = self.run_diagnostic_cli(
                    rows, window_start_ns=1125, window_end_ns=1126,
                )
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual(count == 127, "ring saturation" in result.stderr.lower())
                report = json.loads((output / "report.json").read_text(encoding="utf-8"))
                self.assertEqual(127, report["frame_timing"]["sample_count"])
                self.assertEqual(max(0, count - 125), report["frame_timing"]["presentation_count"])

    def test_cli_rejects_mismatched_installed_apk_hash_before_writing_outputs(self):
        result, output = self.run_diagnostic_cli(
            ["990 1000 998\n", "1001 1010 1008\n"],
            installed_apk_sha256=hashlib.sha256(b"different APK contents").hexdigest(),
        )
        self.assertEqual(2, result.returncode, result.stderr)
        self.assertIn("installed_apk_sha256", result.stderr)
        self.assertIn("does not match", result.stderr)
        self.assertFalse(output.exists())

    def test_cli_accepts_matching_installed_apk_hash(self):
        expected = hashlib.sha256(self.apk.read_bytes()).hexdigest()
        result, output = self.run_diagnostic_cli(
            ["990 1000 998\n", "1001 1010 1008\n"], installed_apk_sha256=expected.upper(),
        )
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        self.assertEqual(expected, report["apk"]["sha256"])
        self.assertIs(report["acceptance_eligible"], False)


    def test_cli_warns_of_possible_truncation_with_126_valid_and_one_pending_slot(self):
        rows = [f"{actual - 2} {actual} {actual - 1}\n" for actual in range(1000, 1126)]
        rows.append("1126 9223372036854775807 1127\n")
        result, output = self.run_diagnostic_cli(rows, window_start_ns=1124, window_end_ns=1125)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("possible truncation", result.stderr.lower())
        self.assertNotIn("ring saturation", result.stderr.lower())
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        self.assertEqual("diagnostic_only", report["status"])
        self.assertIs(report["acceptance_eligible"], False)
        self.assertEqual(127, report["frame_timing"]["sample_count"])
        self.assertEqual(2, report["frame_timing"]["presentation_count"])
        self.assertEqual(1, report["frame_timing"]["p99_ns"])
        frames = (output / "capture.tsv").read_text(encoding="utf-8").splitlines()[2:]
        self.assertEqual(["1124", "1125"], [frame.split("\t")[8] for frame in frames])

    def test_cli_warns_of_possible_truncation_for_pending_only_occupancy(self):
        result, output = self.run_diagnostic_cli(["0 9223372036854775807 0\n"] * 127)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("possible truncation", result.stderr.lower())
        self.assertIn("fewer than two", result.stderr.lower())
        self.assertNotIn("ring saturation", result.stderr.lower())
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        self.assertEqual(127, report["frame_timing"]["discarded_count"])
        self.assertEqual(0, report["frame_timing"]["presentation_count"])
        self.assertIsNone(report["frame_timing"]["p99_ns"])
        self.assertEqual("MIR-CAPTURE\t1\nscenario\toffline-pan\n",
                         (output / "capture.tsv").read_text(encoding="utf-8"))

    def test_cli_excludes_zero_padding_and_malformed_rows_from_occupancy(self):
        rows = ["0 9223372036854775807 0\n"] * 126
        rows += ["0 0 0\n", "bad 9223372036854775807 0\n", "1000 9223372036854775807\n"]
        result, output = self.run_diagnostic_cli(rows)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("fewer than two", result.stderr.lower())
        self.assertNotIn("possible truncation", result.stderr.lower())
        self.assertNotIn("ring saturation", result.stderr.lower())
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        self.assertEqual(len(rows), report["frame_timing"]["discarded_count"])


if __name__ == "__main__":
    unittest.main()
