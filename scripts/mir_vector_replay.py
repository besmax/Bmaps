# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Summarize saved Android SurfaceFlinger snapshots within recorded gesture windows."""

import argparse
import hashlib
import json
from pathlib import Path
import re


LONG_MAX = (1 << 63) - 1


def timestamp_ns(field):
    if not re.fullmatch(r"[0-9]{1,19}", field) or int(field) > LONG_MAX:
        raise ValueError(f"invalid nanosecond timestamp: {field!r}")
    return int(field)


def gesture_windows(events_text):
    starts, ends = {}, {}
    result_codes = []
    for line in events_text.splitlines():
        match = re.fullmatch(r"INSTRUMENTATION_RESULT:\s+(start|end)([0-9]+)=(.*)", line.strip())
        if match:
            boundaries = starts if match[1] == "start" else ends
            index = int(match[2])
            if index in boundaries:
                raise ValueError(f"duplicate gesture boundary: {match[1]}{index}")
            boundaries[index] = timestamp_ns(match[3])
        elif line.startswith("INSTRUMENTATION_CODE:"):
            result_codes.append(line.partition(":")[2].strip())
    if result_codes != ["-1"]:
        raise ValueError("expected successful instrumentation result (code -1)")
    if not starts or starts.keys() != ends.keys() or set(starts) != set(range(len(starts))):
        raise ValueError("expected paired, consecutive gesture indices beginning at zero")
    windows = [(starts[index], ends[index]) for index in range(len(starts))]
    for index, (start, end) in enumerate(windows):
        if not 0 < start < end < LONG_MAX or (index and start <= windows[index - 1][1]):
            raise ValueError(f"invalid or overlapping gesture window {index}")
    return windows


def read_snapshots(pacing_text):
    refresh_period = None
    snapshots = []
    row_count = 0
    for line in pacing_text.splitlines():
        fields = line.split()
        if not fields:
            continue
        if len(fields) == 1:
            period = timestamp_ns(fields[0])
            if period in (0, LONG_MAX) or (refresh_period is not None and period != refresh_period):
                raise ValueError("expected a constant positive SurfaceFlinger refresh period")
            if snapshots and not row_count:
                raise ValueError("empty SurfaceFlinger snapshot")
            refresh_period = period
            snapshots.append(set())
            row_count = 0
        elif len(fields) == 3 and snapshots:
            _, actual, _ = map(timestamp_ns, fields)
            row_count += 1
            if actual not in (0, LONG_MAX):
                snapshots[-1].add(actual)
        else:
            raise ValueError(f"invalid SurfaceFlinger row: {line!r}")
    if not snapshots or not row_count:
        raise ValueError("missing SurfaceFlinger snapshot rows")
    return refresh_period, snapshots


def timing(duration_ns, presentation_count, intervals):
    ordered = sorted(intervals)
    count = len(ordered)
    stats = {
        "duration_ns": duration_ns,
        "presentation_count": presentation_count,
        "presentations_per_second": presentation_count * 1_000_000_000 / duration_ns,
        "interval_count": count,
        "max_interval_ns": ordered[-1] if count else None,
        "intervals_over_25ms": sum(interval > 25_000_000 for interval in ordered),
    }
    for percentile in (50, 95, 99):
        rank = (percentile * count + 99) // 100
        stats[f"p{percentile}_ns"] = ordered[rank - 1] if count else None
    return stats


def summarize(events_text, pacing_text):
    windows = gesture_windows(events_text)
    refresh_period, snapshots = read_snapshots(pacing_text)
    presentations = sorted(set.union(*snapshots))
    populated = [i for i, snapshot in enumerate(snapshots) if snapshot]
    snapshot_gaps = [[left, right] for left, right in zip(populated, populated[1:])
                     if snapshots[left].isdisjoint(snapshots[right])]

    resets = [i for i in range(1, len(snapshots)) if snapshots[i - 1] and not snapshots[i]]
    observed = set()
    for snapshot in snapshots:
        ordered = sorted(snapshot)
        observed.update(zip(ordered, ordered[1:]))

    gestures = []
    pooled_intervals = []
    for index, (start, end) in enumerate(windows):
        accepted = [actual for actual in presentations if start <= actual <= end]
        intervals = [current - previous for previous, current in zip(accepted, accepted[1:])
                     if (previous, current) in observed]
        gestures.append({
            "index": index,
            "start_ns": start,
            "end_ns": end,
            "presentations_ns": accepted,
            **timing(end - start, len(accepted), intervals),
        })
        pooled_intervals.extend(intervals)
    return {
        "version": 1,
        "refresh_period_ns": refresh_period,
        "snapshot_count": len(snapshots),
        "snapshot_gaps": snapshot_gaps,
        **({"history_resets": resets} if resets else {}),
        "gestures": gestures,
        "pooled": timing(sum(gesture["duration_ns"] for gesture in gestures),
                         sum(gesture["presentation_count"] for gesture in gestures), pooled_intervals),
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--events", required=True, type=Path, help="Pinch instrumentation output")
    parser.add_argument("--pacing", required=True, type=Path, help="Concatenated layer latency dumps")
    parser.add_argument("--output", type=Path, help="JSON report path (default: standard output)")
    args = parser.parse_args(argv)
    try:
        events, pacing = args.events.read_bytes(), args.pacing.read_bytes()
        report = summarize(events.decode("utf-8"), pacing.decode("utf-8"))
        report["inputs"] = {
            name: {"filename": path.name, "sha256": hashlib.sha256(data).hexdigest()}
            for name, path, data in (("events", args.events, events), ("pacing", args.pacing, pacing))
        }
        output = json.dumps(report, indent=2, allow_nan=False) + "\n"
        if args.output is None:
            print(output, end="")
        else:
            args.output.write_text(output, encoding="utf-8")
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
