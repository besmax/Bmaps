# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check an RGB24 capture of the full-screen M59 scene, ignoring system bars."""
import argparse
from pathlib import Path


def check(width, height, rgb):
    if len(rgb) != width * height * 3:
        raise ValueError("Unexpected RGB frame size")

    def color(x, y):
        start = (y * width + x) * 3
        return tuple(rgb[start:start + 3])

    def near(point, expected):
        return max(abs(a - b) for a, b in zip(point, expected)) < 9

    if not near(color(width // 2, height // 2), (0, 255, 255)):
        raise ValueError("Missing cyan center")
    line = (125, 165, 190)
    for dx, dy in ((1, 0), (0, 1)):
        origin = (width // 2 + 11, height // 2 + 11)
        start = width // 10 if dx else height // 10
        hits = [i for i in range(start, start + 192)
                if near(color(i if dx else origin[0], i if dy else origin[1]), line)]
        if len(hits) != 6 or any(b - a != 64 for a, b in zip(hits, hits[2:])):
            raise ValueError(f"Incorrect grid spacing along {(dx, dy)}")
    for x, y in ((width // 10, height // 2), (width // 2 + 50, height // 2 + 40)):
        colors = ((39, 72, 94), (29, 55, 75), (125, 165, 190))
        if x > width // 2:
            colors = [tuple((a + b) // 2 for a, b in zip(c, (255, 126, 48))) for c in colors]
        samples = [color(i, j) for i in range(x, x + 64) for j in range(y, y + 64)]
        for expected, minimum in zip(colors, (1600, 1600, 170)):
            if sum(near(point, expected) for point in samples) < minimum:
                raise ValueError(f"Missing grid or blend at {x},{y}: {expected}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("width", type=int)
    parser.add_argument("height", type=int)
    parser.add_argument("rgb", type=Path)
    args = parser.parse_args()
    check(args.width, args.height, args.rgb.read_bytes())
