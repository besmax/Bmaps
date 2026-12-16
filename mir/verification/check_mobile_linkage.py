# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check built mobile artifacts on the host without running target binaries."""

import argparse
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
ANDROID_TARGETS = {
    "arm64-v8a": "aarch64-linux-android",
    "armeabi-v7a": "armv7a-linux-androideabi",
    "x86": "i686-linux-android",
    "x86_64": "x86_64-linux-android",
}
PAGE_ALIGNMENT = 16384


def output(*command):
    return subprocess.check_output(command, text=True)


def check_android(ndk, aar):
    bin_dir, = ndk.glob("toolchains/llvm/prebuilt/*/bin")
    with ZipFile(aar) as archive, TemporaryDirectory(prefix="mir-android-link-") as work:
        manifest = ET.fromstring(archive.read("AndroidManifest.xml"))
        assert manifest.find("uses-sdk").get(
            "{http://schemas.android.com/apk/res/android}minSdkVersion"
        ) == "29"
        assert {name for name in archive.namelist() if name.endswith(".so")} == {
            f"jni/{abi}/libmir.so" for abi in ANDROID_TARGETS
        }
        for abi, triple in ANDROID_TARGETS.items():
            library = archive.extract(f"jni/{abi}/libmir.so", work)
            headers = output(bin_dir / "llvm-readelf", "-lW", library)
            loads = [line.split() for line in headers.splitlines() if line.strip().startswith("LOAD ")]
            assert loads, f"{abi}: missing ELF load segments"
            for segment in loads:
                offset, address = (int(value, 16) for value in segment[1:3])
                assert int(segment[-1], 16) >= PAGE_ALIGNMENT, f"{abi}: {segment}"
                assert (address - offset) % PAGE_ALIGNMENT == 0, f"{abi}: {segment}"
            executable = Path(work) / abi
            subprocess.run(
                [
                    bin_dir / f"{triple}29-clang", "-I", ROOT / "native/include",
                    ROOT / "verification/android_abi_link.c", library, "-o", executable,
                ],
                check=True,
            )
            assert "[libmir.so]" in output(bin_dir / "llvm-readelf", "-d", executable)
            print(f"{abi}: API 29 C ABI linkage and 16 KB ELF load alignment")


def check_ios(device, simulator):
    for binary, platform in ((device, "IOS"), (simulator, "IOSSIMULATOR")):
        arch = output("xcrun", "lipo", "-archs", binary).strip()
        assert arch == "arm64", (binary, arch)
        build = output("xcrun", "vtool", "-show-build", binary)
        assert f"platform {platform}" in build, build
        assert any(line.split() == ["minos", "16.0"] for line in build.splitlines()), build
        symbols = output("xcrun", "nm", "-U", binary)
        for symbol in ("mir_abi_version", "mir_session_create", "mir_session_destroy"):
            assert any(line.endswith(f" _{symbol}") for line in symbols.splitlines()), symbol
        print(f"{platform}: arm64, iOS 16.0 and linked C ABI symbols")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    targets = parser.add_subparsers(dest="target", required=True)
    android = targets.add_parser("android")
    android.add_argument("ndk", type=Path)
    android.add_argument("aar", type=Path)
    ios = targets.add_parser("ios")
    ios.add_argument("device", type=Path)
    ios.add_argument("simulator", type=Path)
    args = parser.parse_args()
    if args.target == "android":
        check_android(args.ndk, args.aar)
    else:
        check_ios(args.device, args.simulator)


if __name__ == "__main__":
    main()
