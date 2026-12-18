# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Compare the sample binaries with an independently generated fixture bundle."""

import argparse
from itertools import product
from pathlib import Path
from zipfile import ZipFile


def verify(binary, name, variants):
    for backend, stage in product(("vulkan", "gles", "metal"), ("vs", "fs")):
        path = variants / f"fixture.{backend}.{stage}.bin"
        data = path.read_bytes()
        if len(data) <= 16 or data not in binary:
            raise SystemExit(f"{name} lacks the expected {path.name}")
    print(f"{name} contains all six variants")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("variants", type=Path)
    parser.add_argument("sample", type=Path, help="Android APK or iOS executable")
    args = parser.parse_args()
    if args.sample.suffix == ".apk":
        with ZipFile(args.sample) as archive:
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
                library = f"lib/{abi}/libmir.so"
                verify(archive.read(library), library, args.variants)
    else:
        verify(args.sample.read_bytes(), args.sample, args.variants)
