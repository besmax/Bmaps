# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import csv
import io
import subprocess
from collections import OrderedDict
from pathlib import Path
from unittest import TestCase, main

HERE = Path(__file__).resolve().parent
FIELDS = (
    "objects images frame visible animated cache_bytes uploads reuses "
    "heap_used_bytes frame_ns max_anchor_error_px"
).split()


class DenseReplayTest(TestCase):
    def verify_csv(self, stream):
        reader = csv.DictReader(stream)
        self.assertEqual(reader.fieldnames, FIELDS)
        for size in (1_000, 10_000, 100_000):
            rows = size // 100
            for images in ("shared", "unique"):
                resident = OrderedDict()
                for frame in range(32):
                    result = next(reader)
                    with self.subTest(size=size, images=images, frame=frame):
                        self.assertEqual(int(result["objects"]), size)
                        self.assertEqual(result["images"], images)
                        self.assertEqual(int(result["frame"]), frame)
                        left = min(frame, 31 - frame)
                        uploads = 0
                        visible = 40 * (rows // 2)
                        for row in range(rows // 4, rows // 4 + rows // 2):
                            for column in range(left, left + 40):
                                marker = row * 100 + column
                                key = marker if images == "unique" else marker % 8
                                if key in resident:
                                    resident.move_to_end(key)
                                else:
                                    uploads += 1
                                    resident[key] = None
                                    if len(resident) > 4096:
                                        resident.popitem(last=False)
                        self.assertEqual(int(result["visible"]), visible)
                        self.assertEqual(int(result["animated"]), visible // 4)
                        self.assertEqual(int(result["uploads"]), uploads)
                        self.assertEqual(int(result["reuses"]), visible - uploads)
                        self.assertEqual(int(result["cache_bytes"]), len(resident) * 256)
                        self.assertGreater(int(result["heap_used_bytes"]), 0)
                        self.assertGreater(int(result["frame_ns"]), 0)
                        expected_error = (0.25, 0.375, 0.5, 0.375)[frame % 4]
                        self.assertEqual(float(result["max_anchor_error_px"]), expected_error)
        self.assertIsNone(next(reader, None))

    def test_replay(self):
        csv_text = subprocess.check_output([HERE / "run.sh"], text=True)
        self.verify_csv(io.StringIO(csv_text))

    def test_reverse_schedule_preserves_each_workload(self):
        text = subprocess.check_output([HERE / "run.sh", "reverse"], text=True)
        lines = text.splitlines()
        blocks = [lines[i:i + 32] for i in range(1, len(lines), 32)]
        self.assertEqual(len(blocks), 6)
        canonical = [lines[0]] + [line for block in reversed(blocks) for line in block]
        self.verify_csv(io.StringIO("\n".join(canonical)))

    def test_recorded_run(self):
        with (HERE / "results.csv").open() as stream:
            self.verify_csv(stream)


if __name__ == "__main__":
    main()
