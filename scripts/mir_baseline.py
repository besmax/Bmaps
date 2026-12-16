# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Summarize owner-collected MapComposeMP Android diagnostic evidence."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import tempfile


LONG_MAX = (1 << 63) - 1
CAPTURE_HEADER = "MIR-CAPTURE\t1\n"
MINIMUM_API = 30
RING_SATURATION_THRESHOLD = 127


def _api_level(metadata):
    api_level = metadata.get("api_level") if isinstance(metadata, dict) else None
    if type(api_level) is not int or api_level < 1:
        raise ValueError("metadata must be a JSON object with a positive integer api_level")
    return api_level


def _presentation_window(metadata):
    if "window_start_ns" not in metadata and "window_end_ns" not in metadata:
        return 0, LONG_MAX
    start = metadata.get("window_start_ns")
    end = metadata.get("window_end_ns")
    if type(start) is not int or type(end) is not int or not 0 <= start <= end <= LONG_MAX:
        raise ValueError("expected both window_start_ns and window_end_ns as ordered "
                         "nonnegative integer nanoseconds within signed 64-bit range")
    return start, end


def _timestamp(field):
    if re.fullmatch(r"[0-9]{1,19}", field):
        value = int(field)
        if value <= LONG_MAX:
            return value
    return None


def _read_presentations(latency_text, window_start, window_end):
    header, _, remaining = latency_text.partition("\n")
    refresh_period = _timestamp(header.strip())
    if refresh_period in (None, 0, LONG_MAX):
        raise ValueError("expected a positive SurfaceFlinger refresh period in nanoseconds")

    sample_count = 0
    occupied_slot_count = 0
    valid_raw_count = 0
    presentations = []
    for row in remaining.splitlines():
        fields = row.split()
        if not fields:
            continue
        sample_count += 1
        if len(fields) != 3:
            continue
        desired, actual, ready = map(_timestamp, fields)
        if None in (desired, actual, ready) or (desired, actual, ready) == (0, 0, 0):
            continue
        occupied_slot_count += 1
        if actual in (0, LONG_MAX):
            continue
        valid_raw_count += 1
        if not window_start <= actual <= window_end:
            continue
        if not presentations or actual > presentations[-1]:
            presentations.append(actual)
    return refresh_period, sample_count, valid_raw_count, occupied_slot_count, presentations


def _frame_timing(refresh_period, sample_count, presentations):
    intervals = sorted(current - previous
                       for previous, current in zip(presentations, presentations[1:]))
    count = len(intervals)
    timing = {
        "refresh_period_ns": refresh_period,
        "sample_count": sample_count,
        "discarded_count": sample_count - len(presentations),
        "presentation_count": len(presentations),
        "interval_count": count,
    }
    for percentile in (50, 95, 99):
        rank = (percentile * count + 99) // 100
        timing[f"p{percentile}_ns"] = intervals[rank - 1] if count else None
    return timing


def _total_pss(meminfo_text):
    summary = re.search(r"^[ \t]*TOTAL PSS:[ \t]*(\S*)", meminfo_text, re.MULTILINE)
    if summary is None:
        summary = re.search(r"^[ \t]*TOTAL[ \t]+([0-9]+)(?=[ \t]|$)", meminfo_text, re.MULTILINE)
    if summary is None or not re.fullmatch(r"[0-9]+", summary[1]):
        raise ValueError("expected a nonnegative TOTAL PSS in the meminfo dump")
    return int(summary[1])


def _fingerprint(path):
    digest = hashlib.sha256()
    size = 0
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            size += len(chunk)
            digest.update(chunk)
    return size, digest.hexdigest()


def _verify_installed_apk_hash(metadata, apk_hash):
    if "installed_apk_sha256" not in metadata:
        return
    installed_hash = metadata["installed_apk_sha256"]
    if not isinstance(installed_hash, str) or not re.fullmatch(r"[0-9a-fA-F]{64}", installed_hash):
        raise ValueError("metadata.installed_apk_sha256 must contain 64 hexadecimal digits")
    if installed_hash.lower() != apk_hash:
        raise ValueError("metadata.installed_apk_sha256 does not match the supplied APK SHA-256")


def _capture(scenario, presentations):
    frames = (
        f"frame\tf{index}\t-\t-\t-\t-\t-\t-\t{actual}\tsurfaceflinger-latency\tmonotonic\n"
        for index, actual in enumerate(presentations, start=1)
    )
    return f"{CAPTURE_HEADER}scenario\t{scenario}\n" + "".join(frames)


def summarize_android_baseline(*, scenario, metadata, latency_text, meminfo_text,
                               apk_path, screenshot_path, warn=None):
    """Return diagnostic measurements and the version 1 Mir capture TSV."""
    if not re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9_.-]*", scenario):
        raise ValueError("invalid scenario identifier")
    api_level = _api_level(metadata)
    window_start, window_end = _presentation_window(metadata)
    report = {
        "scenario": scenario,
        "renderer": "MapComposeMP",
        "metadata": metadata,
        "status": "diagnostic_only",
        "acceptance_eligible": False,
        "frame_timing": None,
        "input_latency_ns": None,
        "overlay_drift_px": None,
        "power_mw": None,
        "total_pss_kib": None,
        "apk": None,
        "screenshot": None,
    }
    if api_level < MINIMUM_API:
        reason = f"Bmaps requires Android API {MINIMUM_API} or later"
        report.update(status="unsupported", unsupported_reason=reason,
                      capture_tsv=f"{CAPTURE_HEADER}unsupported\t{scenario}\t{reason}\n")
        return report

    (refresh_period, sample_count, valid_raw_count, occupied_slot_count,
     presentations) = _read_presentations(latency_text, window_start, window_end)
    total_pss = _total_pss(meminfo_text)
    apk_size, apk_hash = _fingerprint(apk_path)
    _verify_installed_apk_hash(metadata, apk_hash)
    _, screenshot_hash = _fingerprint(screenshot_path)
    if warn is not None:
        if len(presentations) < 2:
            warn(f"fewer than two accepted presentation timestamps ({len(presentations)}). "
                 "Frame intervals are unavailable.")
        if valid_raw_count >= RING_SATURATION_THRESHOLD:
            warn(f"possible SurfaceFlinger ring saturation ({valid_raw_count} valid raw "
                 "presentation timestamps before window filtering). Earlier frames may be missing.")
        elif occupied_slot_count >= RING_SATURATION_THRESHOLD:
            warn(f"possible truncation of SurfaceFlinger history ({occupied_slot_count} occupied "
                 f"ring slots and {valid_raw_count} valid raw presentation timestamps before "
                 "window filtering). Earlier frames may be missing.")
    report.update(
        frame_timing=_frame_timing(refresh_period, sample_count, presentations),
        total_pss_kib=total_pss,
        apk={"size_bytes": apk_size, "sha256": apk_hash},
        screenshot={"filename": screenshot_path.name, "sha256": screenshot_hash},
        capture_tsv=_capture(scenario, presentations),
    )
    return report


def _write_outputs(output_dir, report):
    capture = report.pop("capture_tsv")
    report["capture_file"] = "capture.tsv"
    payloads = {"capture.tsv": capture,
                "report.json": json.dumps(report, indent=2, allow_nan=False) + "\n"}
    output_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output_dir) as temporary:
        staging = Path(temporary)
        for name, payload in payloads.items():
            if (output_dir / name).is_dir():
                raise IsADirectoryError(output_dir / name)
            (staging / name).write_text(payload, encoding="utf-8", newline="\n")
        for name in payloads:
            (staging / name).replace(output_dir / name)


def _print_warning(message):
    print(f"warning: {message}", file=sys.stderr)


def main(argv=None):
    parser = argparse.ArgumentParser(
        description=__doc__,
        epilog="On API 30 or later, pass all four evidence files. On earlier Android "
               "versions, pass only metadata, scenario, and output directory.",
    )
    parser.add_argument("--metadata", required=True, type=Path,
                        help="JSON file with integer api_level and optional inclusive "
                             "window_start_ns and window_end_ns in the presentation clock, "
                             "plus optional installed_apk_sha256")
    parser.add_argument("--scenario", required=True, help="Mir capture scenario identifier")
    parser.add_argument("--latency", type=Path, help="SurfaceFlinger --latency text dump")
    parser.add_argument("--meminfo", type=Path, help="Process dumpsys meminfo text dump")
    parser.add_argument("--screenshot", type=Path, help="Screenshot file")
    parser.add_argument("--apk", type=Path, help="APK file")
    parser.add_argument("--output-dir", required=True, type=Path,
                        help="Directory for capture.tsv and report.json")
    args = parser.parse_args(argv)
    try:
        metadata = json.loads(args.metadata.read_text(encoding="utf-8"))
        latency_text = meminfo_text = None
        if _api_level(metadata) >= MINIMUM_API:
            if None in (args.latency, args.meminfo, args.screenshot, args.apk):
                parser.error("--latency, --meminfo, --screenshot, and --apk are required on API 30 or later")
            latency_text = args.latency.read_text(encoding="utf-8")
            meminfo_text = args.meminfo.read_text(encoding="utf-8")
        report = summarize_android_baseline(
            scenario=args.scenario, metadata=metadata, latency_text=latency_text,
            meminfo_text=meminfo_text, apk_path=args.apk, screenshot_path=args.screenshot,
            warn=_print_warning,
        )
        _write_outputs(args.output_dir, report)
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
