# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Measure Mir motion captures supplied as full-screen PNGs in capture order."""

import argparse
import hashlib
import json
import math
from pathlib import Path
import subprocess
import sys


CELL_WIDTH = 6
PATCH_WIDTH = 36 * CELL_WIDTH
PATCH_HEIGHT = 12
REVISION_MODULUS = 1 << 24
RGB_SIZE = 3
BLACK = b"\x00\x00\x00"
WHITE = b"\xff\xff\xff"
RED = b"\xff\x00\x00"
GREEN = b"\x00\xff\x00"
# The Honor capture maps the two primaries to these RGB triples.
HONOR_RED = bytes((234, 51, 35))
HONOR_GREEN = bytes((117, 251, 76))
SENTINELS = {
    "gpu": (RED * CELL_WIDTH + GREEN * CELL_WIDTH, HONOR_RED * CELL_WIDTH + HONOR_GREEN * CELL_WIDTH),
    "compose": (GREEN * CELL_WIDTH + RED * CELL_WIDTH, HONOR_GREEN * CELL_WIDTH + HONOR_RED * CELL_WIDTH),
}


def decode_png(path):
    with path.open("rb") as source:
        result = subprocess.run(
            ["ffmpeg", "-hide_banner", "-loglevel", "error", "-xerror",
             "-f", "png_pipe", "-c:v", "png", "-i", "pipe:0",
             "-frames:v", "1", "-c:v", "ppm", "-pix_fmt", "rgb24", "-f", "image2pipe", "pipe:1"],
            stdin=source, capture_output=True,
        )
    if result.returncode:
        raise ValueError(result.stderr.decode(errors="replace").strip() or "ffmpeg could not decode PNG")
    magic, dimensions, depth, pixels = result.stdout.split(b"\n", 3)
    width, height = map(int, dimensions.split())
    if (magic != b"P6" or depth != b"255" or width <= 0 or height <= 0
            or len(pixels) != width * height * RGB_SIZE):
        raise ValueError("ffmpeg returned an invalid RGB frame")
    return width, height, pixels


def visible_revision(pixels, start, stride):
    row_size = PATCH_WIDTH * RGB_SIZE
    row = pixels[start:start + row_size]
    if any(pixels[start + y * stride:start + y * stride + row_size] != row
           for y in range(1, PATCH_HEIGHT)):
        return None

    cell_size = CELL_WIDTH * RGB_SIZE
    bits = []
    for offset in range(2 * cell_size, row_size, cell_size):
        cell = row[offset:offset + cell_size]
        if cell == WHITE * CELL_WIDTH:
            bits.append("1")
        elif cell == BLACK * CELL_WIDTH:
            bits.append("0")
        else:
            return None
    if bits[32:] != ["1", "0"]:
        return None

    fields = "".join(bits)
    first, second, third, checksum = (int(fields[index:index + 8], 2) for index in range(0, 32, 8))
    if first ^ second ^ third != checksum:
        return None
    return (first << 16) | (second << 8) | third


def find_patch(pixels, width, height, sentinels):
    matches = [scan_patch(pixels, width, height, s) for s in sentinels if s in pixels]
    detected = [result for result in matches if result[0] != "missing"]
    if len(detected) > 1:
        return "ambiguous", None
    return detected[0] if detected else ("missing", None)


def scan_patch(pixels, width, height, sentinel):
    stride = width * RGB_SIZE
    revision = None
    saw_sentinel = False
    next_row_by_column = {}
    start = pixels.find(sentinel)
    while start != -1:
        y, column = divmod(start, stride)
        if (column % RGB_SIZE == 0 and column + PATCH_WIDTH * RGB_SIZE <= stride
                and next_row_by_column.get(column, 0) <= y <= height - PATCH_HEIGHT
                and all(pixels[start + row * stride:start + row * stride + len(sentinel)] == sentinel
                        for row in range(1, PATCH_HEIGHT))):
            saw_sentinel = True
            candidate = visible_revision(pixels, start, stride)
            if candidate is not None:
                if revision is not None:
                    return "ambiguous", None
                revision = candidate
                next_row_by_column[column] = y + PATCH_HEIGHT
        start = pixels.find(sentinel, start + 1)

    if revision is not None:
        return "ok", revision
    return ("corrupt" if saw_sentinel else "missing"), None


def marker_centers(pixels, width, height):
    stride = width * RGB_SIZE
    cyan_x = cyan_y = cyan_count = 0
    magenta_x = magenta_y = magenta_count = 0
    for y in range(height):
        row = pixels[y * stride:(y + 1) * stride]
        for x, (red, green, blue) in enumerate(zip(row[0::3], row[1::3], row[2::3])):
            if blue < 224:
                continue
            if red <= 136 and green >= 224:
                cyan_x += x
                cyan_y += y
                cyan_count += 1
            elif green <= 136 and red >= 224:
                magenta_x += x
                magenta_y += y
                magenta_count += 1
    cyan = (cyan_x / cyan_count, cyan_y / cyan_count) if cyan_count else None
    magenta = (magenta_x / magenta_count, magenta_y / magenta_count) if magenta_count else None
    return cyan, magenta


def signed_revision_delta(current, reference):
    half_range = REVISION_MODULUS // 2
    return (current - reference + half_range) % REVISION_MODULUS - half_range


def measure_captures(paths):
    frames = []
    seen_images = {}
    previous_revisions = {}
    for index, path in enumerate(paths):
        frame = {"path": str(path), "duplicate_of": None, "revision_delta": None, "marker_offset_px": None}
        frames.append(frame)
        try:
            width, height, pixels = decode_png(path)
        except (OSError, ValueError) as error:
            frame["error"] = str(error)
            for layer in SENTINELS:
                frame[layer] = {"patch": "unreadable", "revision": None, "center_px": None,
                                "unseen_revisions": None}
            continue

        image_key = (width, height, hashlib.sha256(pixels).digest())
        first_index = seen_images.setdefault(image_key, index)
        if first_index != index:
            frame["duplicate_of"] = first_index

        gpu_center, compose_center = marker_centers(pixels, width, height)
        for layer, center in (("gpu", gpu_center), ("compose", compose_center)):
            patch, revision = find_patch(pixels, width, height, SENTINELS[layer])
            unseen = None
            if revision is not None:
                if layer in previous_revisions:
                    step = signed_revision_delta(revision, previous_revisions[layer])
                    if step >= 0:
                        unseen = max(0, step - 1)
                previous_revisions[layer] = revision
            frame[layer] = {"patch": patch, "revision": revision, "center_px": center,
                            "unseen_revisions": unseen}

        gpu_revision = frame["gpu"]["revision"]
        compose_revision = frame["compose"]["revision"]
        if gpu_revision is not None and compose_revision is not None:
            frame["revision_delta"] = signed_revision_delta(compose_revision, gpu_revision)
        if gpu_center is not None and compose_center is not None:
            dx = compose_center[0] - gpu_center[0]
            dy = compose_center[1] - gpu_center[1]
            frame["marker_offset_px"] = {"dx": dx, "dy": dy, "distance": math.hypot(dx, dy)}
    return frames


def main():
    parser = argparse.ArgumentParser(
        description=__doc__,
        epilog=("Offsets are Compose minus GPU in revisions and screen pixels (right and down are positive). "
                "Duplicate indices are zero-based. Unseen revisions count forward gaps between readable "
                "observations of each layer. Exit status 1 indicates an incomplete capture."),
    )
    parser.add_argument("captures", nargs="+", type=Path, metavar="PNG", help="full-screen PNGs in capture order")
    args = parser.parse_args()
    frames = measure_captures(args.captures)
    json.dump({"frames": frames}, sys.stdout, indent=2)
    print()
    return int(any(frame["revision_delta"] is None or frame["marker_offset_px"] is None for frame in frames))


if __name__ == "__main__":
    sys.exit(main())
