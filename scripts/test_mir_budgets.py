# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


VERIFICATION = Path(__file__).resolve().parents[1] / "mir" / "verification"
BUDGETS = VERIFICATION / "budgets-v1.json"
CHECKER = VERIFICATION / "check_budgets.py"


class TestMirBudgets(unittest.TestCase):
    def test_bgfx_comparison_reference_matches_the_dependency_lock(self):
        lock = json.loads((VERIFICATION.parent / "deps/bgfx.lock.json").read_text(encoding="utf-8"))
        revisions = [item["revision"] for item in lock["archives"] if item["repository"] == "bkaradzic/bgfx"]
        self.assertEqual(1, len(revisions))
        status = (VERIFICATION.parents[1] / "docs/5_IMPLEMENTATION_PLAN.md").read_text(encoding="utf-8")
        references = [line for line in status.splitlines() if line.startswith("M56 bgfx reference")]
        self.assertEqual([f"M56 bgfx reference `{revisions[0]}`."], references)

    def test_owner_selection(self):
        selected = json.loads(BUDGETS.read_text(encoding="utf-8"))
        self.assertEqual({
            "version": 1,
            "thresholds_approved_on": "2026-12-16",
            "replay": {
                "refresh_hz": [60, 120], "cache_states": ["cold", "warm"],
                "runs_per_backend_rate_and_cache": 3, "seconds_per_run": 60,
            },
            "pacing": {
                "source": "actual_presentation", "max_p95_intervals": 1,
                "max_p99_intervals": 2, "max_missed_percent": 2, "max_stall_ms": 100,
            },
            "input_to_first_presentation": {"max_p95_ms": 50, "max_p99_ms": 83},
            "api_29_sample_overrides": {
                "refresh_hz": [60], "max_cold_launch_to_presentation_ms": 2000,
                "max_input_p95_ms": 67,
            },
            "presented_marker_drift": {
                "pan_px_per_second": 1000, "zoom_levels_per_second": 2,
                "rotation_degrees_per_second": 90,
                "motions": ["pan", "zoom", "rotation", "combined"],
                "max_p95_px": 2, "max_px": 5,
            },
            "reference_image": {
                "min_matching_percent": 99.5, "max_channel_error_8bit": 3,
                "max_visible_seams": 0, "max_discontinuities": 0,
            },
            "memory": {
                "max_cpu_peak_mib": 192, "max_gpu_peak_mib": 128,
                "cycles": 100, "max_retained_growth_mib": 5,
            },
            "uploads": {"max_mib_per_frame": 8, "max_sustained_mib_per_second": 128},
            "package": {"max_compressed_release_growth_mib_per_abi": 5},
            "idle": {
                "settle_ms": 500, "max_submissions_after_settle": 0,
                "physical_measurement_minutes": 10, "max_incremental_mw": 50,
            },
            "loss_during_upload": {
                "max_recovery_ms": 2000, "max_retries": 2,
                "max_stale_frames": 0, "max_logical_state_losses": 0,
            },
            "geometry": {
                "symbols": 10000, "track_points": 1000000, "polygon_vertices": 100000,
                "actions": ["navigation", "picking", "incremental_updates"],
                "pacing": "same",
            },
        }, selected)

    def check_selection(self, *paths):
        self.assertTrue(CHECKER.is_file(), str(CHECKER))
        return subprocess.run([sys.executable, "-B", CHECKER, *paths],
                              text=True, capture_output=True)

    def test_accepts_default_and_reformatted_copy(self):
        default = self.check_selection()
        self.assertEqual(0, default.returncode, default.stderr)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "selection.json"
            data = json.loads(BUDGETS.read_text(encoding="utf-8"))
            path.write_text(json.dumps(data, sort_keys=True), encoding="utf-8")
            copy = self.check_selection(path)
            self.assertEqual(0, copy.returncode, copy.stderr)

    def assert_rejected(self, path):
        result = self.check_selection(path)
        self.assertNotEqual(0, result.returncode)
        self.assertTrue(result.stderr)
        self.assertNotIn("Traceback", result.stderr)

    def test_rejects_missing_invalid_and_ambiguous_documents(self):
        original = BUDGETS.read_text(encoding="utf-8")
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "selection.json"
            self.assert_rejected(path)
            for content in ("{", "null", "[]", '{"version": 2,' + original.lstrip()[1:]):
                with self.subTest(content=content[:20]):
                    path.write_text(content, encoding="utf-8")
                    self.assert_rejected(path)

    def test_rejects_changed_thresholds_and_incomplete_workloads(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "selection.json"
            for field, value in (
                ("version", 2), ("version", True), ("accepted", True),
                ("idle", None), ("memory.max_gpu_peak_mib", None),
                ("pacing.max_p95_intervals", True), ("pacing.max_p99_intervals", 3),
                ("pacing.max_missed_percent", 2.1), ("pacing.source", "submission"),
                ("api_29_sample_overrides.max_input_p95_ms", 68),
                ("api_29_sample_overrides.max_input_p99_ms", 100),
                ("replay.cache_states", ["warm"]), ("replay.refresh_hz", [60]),
                ("replay.runs_per_backend_rate_and_cache", 2), ("replay.seconds_per_run", 59),
                ("reference_image.min_matching_percent", 99),
                ("presented_marker_drift.motions", ["combined"]),
                ("geometry.track_points", 999999), ("loss_during_upload.max_retries", 3),
            ):
                with self.subTest(field=field, value=value):
                    data = json.loads(BUDGETS.read_text(encoding="utf-8"))
                    group, _, key = field.rpartition(".")
                    target = data[group] if group else data
                    if value is None:
                        del target[key]
                    else:
                        target[key] = value
                    path.write_text(json.dumps(data), encoding="utf-8")
                    self.assert_rejected(path)
