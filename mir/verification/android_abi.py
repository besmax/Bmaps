# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Verify the Android-specific session factory and bgfx binding in a fresh mobile repository."""
import argparse
import difflib
import os
from pathlib import Path
import subprocess
import tempfile
import tomllib
from zipfile import ZipFile


BASELINE = Path(__file__).with_name("android-bindings.api")
EXPORTS = BASELINE.with_name("android-exports.api")


def verify_exports(abi, names):
    expected = set(EXPORTS.read_text().splitlines())
    if names != expected:
        raise ValueError(f"{abi}: missing {sorted(expected - names)}, "
                         f"unexpected {len(names - expected)} including {sorted(names - expected)[:8]}")


ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")


def verify_inventory(archive):
    libraries = sorted(name for name in archive.namelist() if name.endswith(".so"))
    if libraries != sorted(f"jni/{abi}/libmir.so" for abi in ABIS):
        raise ValueError(f"Unexpected native inventory {libraries}")


def verify_native(repository):
    catalog = BASELINE.parents[1] / "gradle/libs.versions.toml"
    version = tomllib.loads(catalog.read_text())["versions"]["android-ndk"]
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    ndk = sdk / "ndk" / version
    nm, = (ndk / "toolchains/llvm/prebuilt").glob("*/bin/llvm-nm")
    aar, = repository.glob("**/mir-android-native/*/*.aar")
    with ZipFile(aar) as archive, tempfile.TemporaryDirectory() as work:
        verify_inventory(archive)
        for abi in ABIS:
            library = archive.extract(f"jni/{abi}/libmir.so", work)
            output = subprocess.check_output([
                nm, "-D", "--defined-only", "--extern-only", "-j", library,
            ], text=True)
            verify_exports(abi, set(output.splitlines()))


def bindings(repository):
    groups = ("bes/max/mir", "io/github/besmax/mir")
    candidates = [path for group in groups
                  for path in (repository / group / "mir-core-android").glob("*/*.aar")]
    if len(candidates) != 1:
        raise ValueError(f"Expected one Android core AAR, found {candidates}")
    artifact = candidates[0]
    with tempfile.TemporaryDirectory() as root:
        with ZipFile(artifact) as archive:
            jar = archive.extract("classes.jar", root)
        javap = Path(os.environ["JAVA_HOME"]) / "bin/javap" if "JAVA_HOME" in os.environ else "javap"
        output = subprocess.check_output([
            javap, "-public", "-s", "-classpath", jar,
            "bes.max.mir.AndroidMirDriverKt", "bes.max.mir.graphics.MirBgfxAndroidNative",
        ], text=True)
    lines = []
    synthetic = False
    for line in output.splitlines():
        if line.startswith("  public "):
            synthetic = " access$" in line
        if synthetic and line.startswith("  "):
            continue
        if line and not line.startswith("Compiled from"):
            lines.append(line)
    return "\n".join(lines) + "\n"


def compare(path, actual):
    expected = path.read_text(encoding="utf-8")
    if expected != actual:
        raise ValueError("".join(difflib.unified_diff(
            expected.splitlines(True), actual.splitlines(True), str(path), "published Android bindings",
        )))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", type=Path)
    parser.add_argument("--update", action="store_true")
    args = parser.parse_args()
    verify_native(args.repository)
    current = bindings(args.repository)
    if args.update:
        BASELINE.write_text(current, encoding="utf-8")
    else:
        compare(BASELINE, current)
