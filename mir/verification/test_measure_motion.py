# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import zlib


CLI = Path(__file__).with_name("measure_motion.py")
RGB = {
    "R": (255, 0, 0), "G": (0, 255, 0), "1": (255, 255, 255), "0": (0, 0, 0),
    "C": (136, 224, 224), "M": (224, 136, 224),
}


def png_chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


class Capture:
    def __init__(self, width=384, height=265):
        self.width = width
        self.height = height
        self.rows = [bytearray(b"\x18\x38\x58" * width) for _ in range(height)]

    def pixel(self, x, y, color):
        self.rows[y][3 * x:3 * x + 3] = bytes(color)

    def cells(self, x, y, symbols):
        span = b"".join(bytes(RGB[symbol]) * 6 for symbol in symbols)
        for row in self.rows[y:y + 12]:
            row[3 * x:3 * x + len(span)] = span

    def patch(self, x, y, sentinel, revision, checksum=None, trailer="10"):
        first, second, third = (revision % (1 << 24)).to_bytes(3, "big")
        if checksum is None:
            checksum = first ^ second ^ third
        self.cells(x, y, f"{sentinel}{first:08b}{second:08b}{third:08b}{checksum:08b}{trailer}")

    def markers(self, gpu, compose):
        for color, center in (("C", gpu), ("M", compose)):
            if center is None:
                continue
            x, y = center
            for dx, dy in ((0, -1), (-1, 0), (1, 0), (0, 1)):
                self.pixel(x + dx, y + dy, RGB[color])
            if color == "C":
                self.pixel(x, y, RGB[color])

    def save(self, path):
        header = struct.pack(">IIBBBBB", self.width, self.height, 8, 2, 0, 0, 0)
        data = zlib.compress(b"".join(b"\x00" + row for row in self.rows))
        path.write_bytes(b"\x89PNG\r\n\x1a\n" + png_chunk(b"IHDR", header)
                         + png_chunk(b"IDAT", data) + png_chunk(b"IEND", b""))
        return path


class MeasureMotionTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)

    def measure(self, *paths, status=0):
        result = subprocess.run([sys.executable, CLI, *paths], capture_output=True, text=True)
        self.assertEqual(status, result.returncode, result.stderr)
        self.assertEqual("", result.stderr)
        frames = json.loads(result.stdout)["frames"]
        self.assertEqual([str(path) for path in paths], [frame["path"] for frame in frames])
        return frames

    def sample(self, name, gpu, compose, gpu_center=(41, 98), compose_center=(44, 94)):
        capture = Capture()
        capture.patch(81, 57, "RG", gpu)
        capture.patch(49, 133, "GR", compose)
        capture.markers(gpu_center, compose_center)
        return capture.save(self.root / name)

    def test_honor_display_colors(self):
        capture = Capture()
        capture.patch(12, 12, "RG", 307)
        capture.patch(12, 28, "GR", 308)
        for row in capture.rows:
            for x in range(12, 24):
                i = x * 3
                for source, displayed in (("R", (234, 51, 35)), ("G", (117, 251, 76))):
                    if row[i:i+3] == bytes(RGB[source]):
                        row[i:i+3] = bytes(displayed)
        capture.markers((80, 120), (97, 120))
        frame, = self.measure(capture.save(self.root / "honor.png"))
        self.assertEqual(1, frame["revision_delta"])

    def test_signed_deltas_at_arbitrary_offsets_including_screen_edges(self):
        capture = Capture()
        capture.cells(168, 0, "RG0001001010100100010101101110000010")
        capture.patch(0, 253, "GR", 0x12A459)
        capture.markers((284, 190), (287, 186))
        positive = capture.save(self.root / "z %d.png")
        negative = self.sample("a.png", 0x12A460, 0x12A459, (65, 156), (62, 160))
        first, second = self.measure(positive, negative)
        self.assertEqual(0x12A456, first["gpu"]["revision"])
        self.assertEqual(0x12A459, first["compose"]["revision"])
        self.assertEqual([284, 190], first["gpu"]["center_px"])
        self.assertEqual([287, 186], first["compose"]["center_px"])
        self.assertEqual(3, first["revision_delta"])
        self.assertEqual({"dx": 3, "dy": -4, "distance": 5}, first["marker_offset_px"])
        self.assertEqual(-7, second["revision_delta"])
        self.assertEqual({"dx": -3, "dy": 4, "distance": 5}, second["marker_offset_px"])

    def test_low24_wrap_in_both_directions_and_half_range_tie(self):
        first, second, third = self.measure(
            self.sample("one.png", 0xFFFFFE, 1),
            self.sample("two.png", 0x1000001, 0xFFFFFE),
            self.sample("three.png", 0, 0x800000),
        )
        self.assertEqual([3, -3, -8388608], [frame["revision_delta"] for frame in (first, second, third)])
        self.assertEqual(1, second["gpu"]["revision"])
        self.assertEqual(2, second["gpu"]["unseen_revisions"])
        self.assertIsNone(second["compose"]["unseen_revisions"])

    def test_revision_gaps_and_duplicate_captures_preserve_sequence(self):
        first = self.sample("3.png", 10, 10)
        after_gap = self.sample("1.png", 14, 11)
        held = self.sample("2.png", 14, 11, compose_center=(48, 96))
        duplicate = self.root / "copy.png"
        duplicate.write_bytes(after_gap.read_bytes())
        frames = self.measure(first, after_gap, held, duplicate)
        self.assertEqual([0, -3, -3, -3], [frame["revision_delta"] for frame in frames])
        self.assertEqual([None, 3, 0, 0], [frame["gpu"]["unseen_revisions"] for frame in frames])
        self.assertEqual([None, 0, 0, 0], [frame["compose"]["unseen_revisions"] for frame in frames])
        self.assertEqual([None, None, None, 1], [frame["duplicate_of"] for frame in frames])

    def test_missing_patch_and_missing_marker_are_independent(self):
        capture = Capture(230, 90)
        capture.markers((20, 45), (24, 45))
        without_patches = capture.save(self.root / "small.png")
        without_marker = self.sample("no-ring.png", 33, 32, compose_center=None)
        first, second = self.measure(without_patches, without_marker, status=1)
        self.assertEqual("missing", first["gpu"]["patch"])
        self.assertEqual("missing", first["compose"]["patch"])
        self.assertIsNone(first["gpu"]["revision"])
        self.assertIsNone(first["revision_delta"])
        self.assertEqual({"dx": 4, "dy": 0, "distance": 4}, first["marker_offset_px"])
        self.assertEqual(-1, second["revision_delta"])
        self.assertEqual([41, 98], second["gpu"]["center_px"])
        self.assertIsNone(second["compose"]["center_px"])
        self.assertIsNone(second["marker_offset_px"])

    def test_checksum_trailer_and_nonuniform_cells_are_corrupt(self):
        paths = []
        for problem in ("checksum", "trailer", "cell"):
            capture = Capture()
            capture.patch(27, 21, "RG", 0x123456, checksum=0 if problem == "checksum" else None,
                          trailer="00" if problem == "trailer" else "10")
            if problem == "cell":
                capture.pixel(27 + 6 * 15 + 1, 21 + 9, (128, 128, 128))
            capture.patch(71, 39, "GR", 0x123457)
            capture.markers((88, 98), (91, 94))
            paths.append(capture.save(self.root / f"{problem}.png"))
        for frame in self.measure(*paths, status=1):
            with self.subTest(path=frame["path"]):
                self.assertEqual("corrupt", frame["gpu"]["patch"])
                self.assertIsNone(frame["gpu"]["revision"])
                self.assertEqual(0x123457, frame["compose"]["revision"])
                self.assertIsNone(frame["revision_delta"])
                self.assertEqual(5, frame["marker_offset_px"]["distance"])

    def test_multiple_valid_patches_for_one_layer_are_ambiguous(self):
        capture = Capture()
        capture.patch(30, 21, "RG", 4)
        capture.patch(46, 61, "RG", 4)
        capture.patch(71, 44, "GR", 5)
        capture.markers((88, 98), (91, 94))
        frame, = self.measure(capture.save(self.root / "duplicate-patch.png"), status=1)
        self.assertEqual("ambiguous", frame["gpu"]["patch"])
        self.assertIsNone(frame["gpu"]["revision"])
        self.assertIsNone(frame["revision_delta"])

    def test_marker_centers_use_inclusive_m28_thresholds_and_pixel_means(self):
        capture = Capture()
        capture.patch(75, 12, "RG", 17)
        capture.patch(75, 28, "GR", 17)
        for x, y in ((18, 30), (19, 30), (26, 33), (17, 33)):
            capture.pixel(x, y, RGB["C"])
        for x, y in ((22, 38), (28, 38), (27, 39), (25, 38)):
            capture.pixel(x, y, RGB["M"])
        for index, color in enumerate(((137, 224, 224), (136, 223, 224), (136, 224, 223),
                                       (224, 137, 224), (223, 136, 224), (224, 136, 223))):
            capture.pixel(310 + index, 200, color)
        frame, = self.measure(capture.save(self.root / "thresholds.png"))
        self.assertEqual(0, frame["revision_delta"])
        self.assertEqual([20, 31.5], frame["gpu"]["center_px"])
        self.assertEqual([25.5, 38.25], frame["compose"]["center_px"])
        self.assertEqual(5.5, frame["marker_offset_px"]["dx"])
        self.assertEqual(6.75, frame["marker_offset_px"]["dy"])
        self.assertAlmostEqual(8.707037383634, frame["marker_offset_px"]["distance"])

    def test_bad_png_retains_its_row_and_does_not_stop_later_captures(self):
        before = self.sample("before.png", 7, 7)
        invalid = self.root / "broken.png"
        invalid.write_bytes(b"\x89PNG\r\n\x1a\n")
        after = self.sample("after.png", 9, 8)
        _, bad, last = self.measure(before, invalid, after, status=1)
        self.assertTrue(bad["error"])
        self.assertIsNone(bad["revision_delta"])
        self.assertIsNone(bad["marker_offset_px"])
        self.assertEqual(-1, last["revision_delta"])
        self.assertEqual(1, last["gpu"]["unseen_revisions"])


class BaseControlTest(unittest.TestCase):
    def test_detects_misaligned_tip_and_refuses_missing_shapes(self):
        from measure_base_motion import offset
        capture = Capture()
        def measure():
            return offset(b"".join(capture.rows), capture.width, capture.height)

        self.assertIsNone(measure())
        for y in range(90, 110):
            for x in range(90, 110):
                capture.pixel(x, y, RGB["C"])
        self.assertIsNone(measure())
        for y in range(84, 99):
            for x in range(98, 106):
                capture.pixel(x, y, RGB["1"])
        self.assertEqual((2.0, -1.0), measure())
        capture.pixel(300, 240, RGB["C"])
        self.assertIsNone(measure())


if __name__ == "__main__":
    unittest.main()
