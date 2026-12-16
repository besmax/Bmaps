# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Print packaged native library payload sizes and simulator executable bytes as JSON."""

import argparse
import json
from pathlib import Path
import stat
from zipfile import BadZipFile, ZipFile


EXPECTED_ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")


def android_sizes(apk):
    libraries = {abi: {} for abi in EXPECTED_ABIS}
    try:
        with ZipFile(apk) as archive:
            for entry in archive.infolist():
                parts = entry.filename.split("/")
                if len(parts) != 3 or parts[0] != "lib" or not parts[2].endswith(".so"):
                    continue
                _, abi, name = parts
                if abi not in libraries:
                    raise ValueError(f"{apk}: unexpected ABI in {entry.filename}")
                if name in libraries[abi] or entry.file_size == 0:
                    raise ValueError(f"{apk}: duplicate or empty {entry.filename}")
                libraries[abi][name] = {
                    "compressed_bytes": entry.compress_size,
                    "uncompressed_bytes": entry.file_size,
                }
    except BadZipFile as error:
        raise ValueError(f"{apk}: {error}") from error

    report = {}
    for abi, entries in libraries.items():
        if "libmir.so" not in entries:
            raise ValueError(f"{apk}: missing lib/{abi}/libmir.so")
        report[abi] = {
            "libraries": entries,
            "compressed_bytes": sum(size["compressed_bytes"] for size in entries.values()),
            "uncompressed_bytes": sum(size["uncompressed_bytes"] for size in entries.values()),
        }
    return report


def executable_size(path):
    info = path.stat()
    if not stat.S_ISREG(info.st_mode) or info.st_size == 0:
        raise ValueError(f"{path}: expected a nonempty simulator executable file")
    return info.st_size


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="Mir sample APK containing all four ABIs")
    parser.add_argument("simulator_executable", type=Path, help="iosSimulatorArm64/MirProbe.app/MirProbe")
    args = parser.parse_args()
    try:
        report = {
            "android": android_sizes(args.apk),
            "simulator_executable_bytes": executable_size(args.simulator_executable),
        }
    except (OSError, ValueError) as error:
        parser.exit(1, f"{error}\n")
    print(json.dumps(report, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
