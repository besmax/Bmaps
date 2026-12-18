# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Check RGB24 pixels for the rotated, clipped and blended Direct raster scene."""
import sys
from pathlib import Path


def check(width, height, rgb):
    if len(rgb) != width * height * 3:
        raise ValueError("Unexpected RGB frame size")
    for x, y, expected in (
        (.05, .5, (17, 34, 51)),
        (.95, .5, (17, 34, 51)),
        (.2, .2, (255, 0, 0)),
        (.8, .2, (0, 255, 0)),
        (.2, .8, (0, 0, 255)),
        (.8, .8, (255, 255, 255)),
        (.4, .4, (191, 64, 64)),
        (.6, .6, (191, 191, 191)),
    ):
        offset = (int(y * height) * width + int(x * width)) * 3
        actual = tuple(rgb[offset:offset+3])
        if max(abs(a-b) for a,b in zip(actual, expected)) > 4:
            raise ValueError(f"{x},{y} expected {expected} got {actual}")


if __name__ == "__main__":
    check(int(sys.argv[1]), int(sys.argv[2]), Path(sys.argv[3]).read_bytes())
