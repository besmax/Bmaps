# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Measure only the M27 base control, with one white pin over a cyan disc."""

import argparse
import csv
from pathlib import Path
import sys

from measure_motion import SENTINELS, decode_png, find_patch


def offset(pixels, width, height):
    cyan = []
    for i in range(0, len(pixels), 3):
        if pixels[i] <= 136 and pixels[i + 1] >= 224 and pixels[i + 2] >= 224:
            cyan.append(divmod(i // 3, width))
            if len(cyan) > 484:
                return None
    if not cyan:
        return None
    ys, xs = zip(*cyan)
    if not all(18 <= max(axis) - min(axis) + 1 <= 22 for axis in (xs, ys)):
        return None
    x = (min(xs) + max(xs) + 1) / 2
    y = (min(ys) + max(ys) + 1) / 2
    if y < 21 or y + 3 > height:
        return None
    white = []
    for row in range(int(y) - 21, int(y) + 3):
        for col in range(int(x) - 8, int(x) + 8):
            i = (row * width + col) * 3
            if min(pixels[i:i + 3]) > 220:
                white.append((row, col))
    if not 80 <= len(white) <= 180:
        return None
    bottom = white[-1][0]
    tip = [col for row, col in white if row == bottom]
    return (min(tip) + max(tip) + 1) / 2 - x, bottom + 1 - y


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("captures", type=Path, nargs="+")
    out = csv.writer(sys.stdout, lineterminator="\n")
    out.writerow(("capture", "gpu_revision", "tip_dx_px", "tip_dy_px"))
    incomplete = False
    for path in parser.parse_args().captures:
        width, height, pixels = decode_png(path)
        _, revision = find_patch(pixels, width, height, SENTINELS["gpu"])
        delta = offset(pixels, width, height)
        incomplete |= revision is None or delta is None
        out.writerow((path.stem, revision, *(delta or (None, None))))
    return int(incomplete)


if __name__ == "__main__":
    sys.exit(main())
