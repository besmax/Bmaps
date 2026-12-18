# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Inspect a fresh local Mir Maven repository before running the isolated consumer."""

import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
from zipfile import ZipFile

MIR = Path(__file__).resolve().parents[1]
IOS_TARGETS = ("ios_arm64", "ios_simulator_arm64")


def verify_notices(archive, prefix):
    inventory = json.loads((MIR / "deps/bgfx.lock.json").read_text())["notices"]
    for name in inventory:
        source = MIR / "sample-assets/third-party/bgfx" / name
        entry = f"{prefix}/mir/third-party/bgfx/{name}"
        if entry not in archive.namelist() or archive.read(entry) != source.read_bytes():
            raise ValueError(f"{archive.filename}: missing or changed {entry}")


def verify_android(path):
    with ZipFile(path) as aar:
        verify_notices(aar, "assets")
        libraries = {f"jni/{abi}/libmir.so" for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")}
        if {name for name in aar.namelist() if name.endswith(".so")} != libraries:
            raise ValueError(f"{path}: expected only {sorted(libraries)}")
        for library in libraries:
            data = aar.read(library)
            for method in ("start", "resize", "upload", "frame", "stop"):
                symbol = f"Java_bes_max_mir_graphics_MirBgfxAndroidNative_{method}".encode()
                if symbol + b"\0" not in data:
                    raise ValueError(f"{library}: missing {symbol}")
            if b"Java_bes_max_mir_sample_" in data or b"MirDirectAndroidNative" in data:
                raise ValueError(f"{library}: unexpected sample or Direct binding")


def verify_android_core(path):
    with ZipFile(path) as aar, ZipFile(BytesIO(aar.read("classes.jar"))) as classes:
        names = classes.namelist()
        if "bes/max/mir/graphics/MirBgfxAndroidNative.class" not in names:
            raise ValueError(f"{path}: missing Android raster binding")
        if any("MirDirectAndroidNative" in name or name.startswith("bes/max/mir/sample/") for name in names):
            raise ValueError(f"{path}: unexpected sample or Direct class")


def interop_metadata(variants, target):
    entries = [entry for variant in variants
               if variant["attributes"].get("org.jetbrains.kotlin.native.target") == target
               and variant["attributes"].get("org.gradle.usage") == "kotlin-api"
               for entry in variant.get("files", []) if entry["url"].endswith("-cinterop-mir.klib")]
    if len(entries) != 1:
        raise ValueError(f"{target}: missing or ambiguous cinterop API artifact")
    return entries[0]


def verify_interop(path, target):
    with ZipFile(path) as klib:
        verify_notices(klib, "default/resources")
        manifest = klib.read("default/manifest").decode().splitlines()
        linker = next((line for line in manifest if line.startswith("linkerOpts=")), "")
        if f"native_targets={target}" not in manifest:
            raise ValueError(f"{path}: expected target {target}")
        frameworks = ("OpenGLES", "Metal", "UIKit", "CoreGraphics", "QuartzCore", "IOKit", "CoreFoundation", "Foundation")
        flags = ["-lc++", "-lz"] + [f"-framework {name}" for name in frameworks]
        for flag in flags:
            if flag + " " not in linker + " ":
                raise ValueError(f"{path}: missing linker option {flag}")
        archives = {f"default/targets/{target}/included/lib{name}.a"
                    for name in ("mir_core", "bgfx", "bimg", "bx", "mir_bgfx_shaders")}
        if {name for name in klib.namelist() if name.endswith(".a")} != archives:
            raise ValueError(f"{path}: expected {sorted(archives)}")
        for name in archives:
            with klib.open(name) as stream:
                if stream.read(8) != b"!<arch>\n" or not stream.read(1):
                    raise ValueError(f"{path}: invalid archive {name}")


def verify_repository(repository, mobile):
    group = repository / "bes/max/mir"
    modules = {"mir-core", "mir-core-jvm", "mir-compose", "mir-compose-jvm", "mir-test-support"}
    if mobile:
        modules.add("mir-android-native")
        for module in ("mir-core", "mir-compose"):
            modules.update(f"{module}-{suffix}" for suffix in ("android", "iosarm64", "iossimulatorarm64"))
    found = {path.name for path in group.iterdir() if path.is_dir()}
    if found != modules:
        raise ValueError(f"Unexpected or missing Mir modules: {sorted(found ^ modules)}")
    if not mobile:
        return
    aar, = (group / "mir-android-native").glob("*/*.aar")
    verify_android(aar)
    core, = (group / "mir-core-android").glob("*/*.aar")
    verify_android_core(core)
    for target in IOS_TARGETS:
        directory = group / ("mir-core-" + target.replace("_", ""))
        metadata, = directory.glob("*/*.module")
        entry = interop_metadata(json.loads(metadata.read_text())["variants"], target)
        # Maven timestamps snapshots on disk, while Gradle metadata retains the base version.
        artifact, = directory.glob("*/*-cinterop-mir.klib")
        if hashlib.sha256(artifact.read_bytes()).hexdigest() != entry["sha256"]:
            raise ValueError(f"{artifact}: cinterop checksum differs from Gradle metadata")
        verify_interop(artifact, target)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository", type=Path)
    parser.add_argument("scope", choices=("mobile", "portable"))
    args = parser.parse_args()
    verify_repository(args.repository, args.scope == "mobile")
