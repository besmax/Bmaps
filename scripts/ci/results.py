# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from collections import Counter
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


REPORTS = {
    "host": ("test-results/testAndroidHostTest", "test-results/testDebugUnitTest"),
    "android": ("outputs/androidTest-results", "outputs/androidDeviceTest-results"),
    "ios": ("test-results/iosSimulatorArm64Test",),
}


def reports(root, job):
    for directory in REPORTS[job]:
        for modules in ("androidApp", "shared", "core/*", "domain/*", "feature/*"):
            yield from root.glob(f"{modules}/build/{directory}/**/TEST-*.xml")


def outcome(case):
    if case.find("failure") is not None or case.find("error") is not None:
        return "failed"
    if case.find("skipped") is not None:
        return "skipped"
    return "passed"


def summarize(root, job):
    return Counter(outcome(case) for path in reports(root, job) for case in ET.parse(path).iter("testcase"))


if __name__ == "__main__":
    counts = summarize(Path.cwd(), sys.argv[1])
    print("| Passed | Failed | Skipped |")
    print("| ---: | ---: | ---: |")
    print(f"| {counts['passed']} | {counts['failed']} | {counts['skipped']} |")
    if not counts["passed"] and not counts["failed"]:
        sys.exit("No executed tests found in JUnit XML reports")
    sys.exit(1 if counts["failed"] else 0)
