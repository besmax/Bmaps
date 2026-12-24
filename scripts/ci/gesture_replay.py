# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Compare two debug builds using the same offline map and Android emulator."""
import argparse
from pathlib import Path
import re
import subprocess


CASES = ("fling", "stationaryRelease")
RUNNER = "bes.max.bmaps.test/androidx.test.runner.AndroidJUnitRunner"


def verify(results):
    starts = set()
    ends = set()
    for case in CASES:
        samples = results[case]
        if len(samples) != 4 or len(set(samples)) != 1:
            raise ValueError(f"{case} was not repeatable across both profiles: {samples}")
        start, end = samples[0]
        if start == end:
            raise ValueError(f"{case} did not move the fixture")
        starts.add(start)
        ends.add(end)
    if len(starts) != 1 or len(ends) != 2:
        raise ValueError("Expected identical starting pixels and different release outcomes")


def run(adb, serial, profiles, reset):
    def command(*args):
        return subprocess.check_output([adb, "-s", serial, *args], text=True, timeout=180)

    if command("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise ValueError("Use a dedicated emulator with an empty Bmaps library")
    if profiles[0].samefile(profiles[1]):
        raise ValueError("Provide separate composite and Maven APK directories")
    results = {case: [] for case in CASES}
    for directory in profiles:
        for name in ("androidApp-debug.apk", "androidApp-debug-androidTest.apk"):
            command("install", "-r", "-t", str(directory / name))
        for _ in range(2):
            for case in CASES:
                if reset and command("shell", "pm", "clear", "bes.max.bmaps").strip() != "Success":
                    raise RuntimeError("Could not reset the test app")
                output = command("shell", "am", "instrument", "-w", "-r", "-e", "class",
                                 f"bes.max.bmaps.GestureReplayTest#{case}", RUNNER)
                matches = re.findall(r"^INSTRUMENTATION_STATUS: mirReplay=([0-9a-f]{64})/([0-9a-f]{64})$",
                                     output, re.MULTILINE)
                if len(matches) != 1 or "OK (1 test)" not in output:
                    raise RuntimeError(output[-2000:])
                print(directory, case, *matches[0], flush=True)
                results[case].append(matches[0])
    verify(results)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("composite", type=Path)
    parser.add_argument("maven", type=Path)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--reset-app", action="store_true",
                        help="Delete all Bmaps data on the dedicated emulator before each replay")
    args = parser.parse_args()
    run(args.adb, args.serial, [args.composite, args.maven], args.reset_app)
