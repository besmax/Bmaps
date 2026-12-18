# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import argparse
from pathlib import Path
import subprocess
import sys


def main():
    parser = argparse.ArgumentParser(description="Check the linked Bmaps Mir smoke framework.")
    parser.add_argument("framework", type=Path)
    parser.add_argument("--require-m21", action="store_true", help="also require mir_bgfx_start")
    args = parser.parse_args()
    framework = args.framework
    binary = framework / framework.stem

    try:
        defined = subprocess.check_output(["xcrun", "nm", "-jU", str(binary)], text=True)
        undefined = subprocess.check_output(["xcrun", "nm", "-ju", str(binary)], text=True)
    except (OSError, subprocess.CalledProcessError) as error:
        print(error, file=sys.stderr)
        return 2

    required = {"_mir_probe_start", "__ZN4bgfx4initERKNS_4InitE"}
    if args.require_m21:
        required.add("_mir_bgfx_start")
    missing = required.difference(defined.splitlines())
    unresolved = {
        symbol for symbol in undefined.splitlines()
        if symbol.startswith(("_mir_", "_bgfx_", "__ZN4bgfx", "__ZNK4bgfx"))
    }
    if missing:
        print("Missing definitions:", *sorted(missing), file=sys.stderr)
    if unresolved:
        print("Unresolved Mir or bgfx symbols:", *sorted(unresolved), file=sys.stderr)
    if missing or unresolved:
        return 1

    print(f"{framework}: Mir and bgfx link symbols verified")
    return 0


if __name__ == "__main__":
    sys.exit(main())
