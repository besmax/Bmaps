# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Summarize overlapping Android SurfaceFlinger latency dumps for a single physical layer."""

import argparse
import json
from pathlib import Path


def merge_polls(polls, start, end):
    period = None
    samples = []
    for poll in polls:
        lines = poll.strip().splitlines()
        if not lines or int(lines[0]) <= 0 or period not in (None, int(lines[0])):
            raise ValueError("Missing or changing refresh interval")
        period = int(lines[0])
        present = []
        for line in lines[1:]:
            _, stamp, _ = map(int, line.split())
            if stamp in (0, 2**63 - 1) or not start <= stamp <= end:
                continue
            if present and stamp <= present[-1]:
                raise ValueError("Non-monotonic timestamps")
            present.append(stamp)
        if samples and present and samples[-1] not in present:
            raise ValueError("Missing overlap between polls")
        if present:
            samples.extend(present[present.index(samples[-1]) + 1:] if samples else present)
    if not period:
        raise ValueError("Missing trace")
    return period, samples


def summarize(period, stamps):
    gaps = sorted(b - a for a, b in zip(stamps, stamps[1:]))
    if not gaps or gaps[0] <= 0 or period <= 0:
        raise ValueError("No valid presentation intervals")
    missed = sum(max(0, (gap + period // 2) // period - 1) for gap in gaps)
    result = {f"p{q}_ms": gaps[(len(gaps) * q - 1) // 100] / 1e6 for q in (50, 95, 99)}
    return dict(result, period_ns=period, frames=len(stamps), longest_ms=gaps[-1] / 1e6,
                missed_percent=100 * missed / (len(gaps) + missed), input_ms=None)


def compare(first, second):
    keys = ("preset", "seed", "count", "emitted", "cache", "width", "height", "hz",
            "replay", "source", "represented")
    return all(first.get(key) is not None and first[key] == second.get(key) for key in keys)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("polls", type=Path, nargs="+")
    parser.add_argument("--start", type=int, required=True)
    parser.add_argument("--end", type=int, required=True)
    parser.add_argument("--compare", type=Path, nargs=2)
    args = parser.parse_args()
    if args.compare and not compare(*(json.loads(path.read_text()) for path in args.compare)):
        parser.error("Workloads differ or are incomplete")
    print(json.dumps(summarize(*merge_polls([p.read_text() for p in args.polls], args.start, args.end))))


if __name__ == "__main__":
    main()
