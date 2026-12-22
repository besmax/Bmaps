# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Capture matched Mir Lab swipes and compare SurfaceFlinger presentation intervals."""

import argparse
import json
from pathlib import Path
import re
import shlex
from statistics import median
import subprocess

from presentation import merge_polls, summarize


SWIPES = ("input swipe 1520 1410 475 1410 540", "input swipe 475 1410 1520 1410 540")
PROTOCOL = " && ".join(["{poll}"] + [f"{swipe} && sleep .12 && {{poll}}" for swipe in SWIPES])
METRICS = ("frames", "p50_ms", "p95_ms", "p99_ms", "longest_ms", "missed_percent")


def measure(trace, strict=False, intervals=None):
    polls = []
    for line in trace.splitlines():
        if not line.strip():
            continue
        if len(line.split()) == 1:
            polls.append([])
        if not polls:
            raise ValueError("Missing refresh interval")
        polls[-1].append(line)
    if len(polls) != 3:
        raise ValueError("Expected baseline and two swipe polls")

    results = []
    previous = []
    for lines in polls:
        if strict and any(row.split()[1] == str(2**63 - 1) for row in lines[1:]):
            raise ValueError("Unresolved presentation at a swipe boundary")
        poll = "\n".join(lines)
        period, stamps = merge_polls(previous + [poll], 1, 2**63 - 2)
        if previous:
            samples = stamps[baseline:]
            if strict and (len(samples) < 2 or not 450_000_000 <= samples[-1] - samples[0] <= 660_000_000):
                raise ValueError("Incomplete or contaminated 540 ms swipe window")
            results.append(summarize(period, samples))
            if intervals is not None:
                intervals.extend(b - a for a, b in zip(samples, samples[1:]))
        if not stamps:
            raise ValueError("Empty baseline")
        baseline = len(stamps)
        previous.append(poll)
    return results


def package_pattern(package):
    if not re.fullmatch(r"[a-zA-Z]\w*(?:\.[a-zA-Z]\w*)+", package, re.ASCII):
        raise ValueError("Invalid Android package")
    return r"(?<![\w.])" + re.escape(package) + "/"


def select_layer(listing, package):
    activity = package_pattern(package)
    matches = []
    for line in listing.splitlines():
        name = re.sub(r"^RequestedLayerState\{(.*) parentId=.*", r"\1", line.strip())
        if re.search(r"SurfaceView.*" + activity + r".*\(BLAST\)", name):
            matches.append(name)
    if len(matches) != 1:
        raise ValueError(f"Expected one application SurfaceView, found {len(matches)}")
    return matches[0]


def active_driver(shell, package):
    package_pattern(package)
    pid = shell(f"pidof {package}").strip()
    if not pid.isdecimal():
        raise ValueError("Expected one application process")
    log = shell(f"logcat -d --pid={pid} -s MirGraphics")
    starts = re.findall(r"implementation=(\w+) backend=(\w+) status=(-?\d+)", log)
    if not starts or starts[-1][1:] != ("Vulkan", "0") or starts[-1][0] not in ("Bgfx", "Direct"):
        raise ValueError("Cannot verify Vulkan startup for the active process")
    return starts[-1][0].lower()


def focused_layer(shell, package):
    if not re.search(r"mFocusedApp=.*" + package_pattern(package), shell("dumpsys window")):
        raise ValueError("Application is not focused")
    return select_layer(shell("dumpsys SurfaceFlinger --list"), package)


def capture(shell, serial, scene, repeats, package):
    if repeats < 2:
        raise ValueError("At least two repeats required")
    layer = focused_layer(shell, package)
    poll = f"dumpsys SurfaceFlinger --latency {shlex.quote(layer)}"
    command = PROTOCOL.format(poll=poll)
    traces = []
    for _ in range(repeats):
        trace = shell(command)
        if focused_layer(shell, package) != layer:
            raise ValueError("SurfaceView changed during capture")
        measure(trace)
        traces.append(trace)
    return dict(serial=serial, scene=scene, layer=layer, protocol=PROTOCOL, traces=traces)


def report(run):
    gaps = []
    pairs = [measure(trace, strict="driver" in run, intervals=gaps) for trace in run["traces"]]
    if len(pairs) < 2 or run["protocol"] != PROTOCOL:
        raise ValueError("Incomplete or incompatible capture")
    periods = {item["period_ns"] for pair in pairs for item in pair}
    if len(periods) != 1:
        raise ValueError("Refresh changed across repeats")
    period = periods.pop()
    gaps.sort()
    missed = sum(max(0, (gap + period // 2) // period - 1) for gap in gaps)
    pooled = dict(intervals=len(gaps), frames=len(gaps) + 2 * len(pairs), missed=missed,
                  longest_ms=gaps[-1] / 1e6)
    for q in (50, 95, 99):
        pooled[f"p{q}_ms"] = (None if q == 99 and len(gaps) < 100
                              else gaps[(len(gaps) * q - 1) // 100] / 1e6)
    return dict(serial=run["serial"], scene=run["scene"], period_ns=period, pooled=pooled,
                repeats=len(pairs), left=[p[0] for p in pairs], right=[p[1] for p in pairs])


def compare(first, second):
    before, after = report(first), report(second)
    keys = ("serial", "scene", "period_ns", "repeats")
    if any(not before[key] or before[key] != after[key] for key in keys):
        raise ValueError("Device, scene, refresh or repeat count differs")
    result = {key: before[key] for key in keys}
    result["pooled"] = dict(before=before["pooled"], after=after["pooled"])
    for direction in ("left", "right"):
        delta = {
            key: median(b[key] for b in after[direction]) - median(a[key] for a in before[direction])
            for key in METRICS
        }
        result[direction] = dict(before=before[direction], after=after[direction], median_delta=delta)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="mode", required=True)
    collect = modes.add_parser("capture")
    collect.add_argument("output", type=Path)
    collect.add_argument("--package", required=True)
    collect.add_argument("--adb", default="adb")
    collect.add_argument("--serial", required=True)
    collect.add_argument("--scene", required=True)
    collect.add_argument("--repeats", type=int, default=5)
    diff = modes.add_parser("compare")
    diff.add_argument("before", type=Path)
    diff.add_argument("after", type=Path)
    args = parser.parse_args()
    try:
        if args.mode == "capture":
            def shell(command):
                return subprocess.check_output([args.adb, "-s", args.serial, "shell", command],
                                               text=True, timeout=30)

            driver = active_driver(shell, args.package)
            initial_layer = focused_layer(shell, args.package)
            shell(" && sleep .12 && ".join(SWIPES) + " && sleep 1")
            run = capture(shell, args.serial, args.scene, args.repeats, args.package)
            if active_driver(shell, args.package) != driver or initial_layer != run["layer"]:
                raise ValueError("Renderer changed during warmup or capture")
            run["driver"] = driver
            result = report(run)
            with args.output.open("x") as output:
                json.dump(run, output)
        else:
            before = json.loads(args.before.read_text())
            after = json.loads(args.after.read_text())
            if before.get("driver") != "bgfx" or after.get("driver") != "direct":
                raise ValueError("Expected bgfx then Direct Vulkan captures")
            result = compare(before, after)
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        parser.error(str(error))
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
