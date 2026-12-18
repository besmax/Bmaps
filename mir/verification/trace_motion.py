# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Join one motion run per JSON and sibling log, omitting raw log lines and device identifiers."""

import argparse
import csv
import json
from pathlib import Path
import sys


def number(row, field):
    value = row.get(field, "")
    return int(value) if value.isascii() and value.isdigit() else 0


def join_motion(frame, lines):
    revision = frame["gpu"]["revision"]
    unknown = (None, None, None)
    if revision is None:
        return unknown
    rows = [dict(token.split("=", 1) for token in line.split() if "=" in token) for line in lines]
    matches = [r for r in rows if number(r, "revision") > 0 and number(r, "revision") % (1 << 24) == revision]
    if len(matches) != 1:
        return unknown
    row = matches[0]
    if "generation" in row and "replay" not in row:
        start, shown = number(row, "inputNanos"), number(row, "presentedTimeNanos")
        if start and shown >= start and shown - start == number(row, "latencyNanos"):
            return start, None, shown
    start, returned = number(row, "inputNs"), number(row, "submitReturnNs")
    if not start or returned < start or not number(row, "owner"):
        return unknown

    def same_submission(confirmation):
        if "generation" not in row:
            return "generation" not in confirmation and "backend" not in row
        return (row.get("backend") == "Gles" and number(row, "generation") > 0
                and row["generation"] == confirmation.get("generation")
                and row["revision"] == confirmation.get("confirmedRevision")
                and confirmation.get("latencyNs", "").isascii()
                and confirmation.get("latencyNs", "").isdigit()
                and number(confirmation, "presentNs") - start == number(confirmation, "latencyNs"))

    times = [number(r, "presentNs") for r in rows
             if r.get("source") == "EGL_DISPLAY_PRESENT_TIME_ANDROID"
             and same_submission(r)
             and row.get("eglId", "").isdigit()
             and all(r.get(k) == row[k] for k in ("owner", "eglId", "inputNs"))]
    return start, returned, times[0] if len(times) == 1 and times[0] >= start else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reports", type=Path, nargs="+")
    out = csv.writer(sys.stdout, lineterminator="\n")
    out.writerow(("sample", "backend", "motion", "gpu", "compose", "delta", "distance_px",
                  "input_ns", "return_ns", "present_ns"))
    for report in parser.parse_args().reports:
        lines = report.with_suffix(".log").read_text().splitlines()
        sample, backend, motion = report.stem.split("-")
        for frame in json.loads(report.read_text())["frames"]:
            offset = frame["marker_offset_px"]
            out.writerow((sample, backend, motion, frame["gpu"]["revision"], frame["compose"]["revision"],
                          frame["revision_delta"], round(offset["distance"], 3) if offset else None,
                          *join_motion(frame, lines)))


if __name__ == "__main__":
    main()
