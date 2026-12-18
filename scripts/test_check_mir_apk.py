# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile


SCRIPT = Path(__file__).with_name("check_mir_apk.py")
BRIDGE = "Lbes/max/mir/graphics/MirBgfxAndroidNative;"
APP = "Lbes/max/bmaps/Test;"
RECOVERY = "Lbes/max/mir/Recovery;"
JNI = "Java_bes_max_mir_graphics_MirBgfxAndroidNative_"


def dex(types, definitions):
    strings = 112
    type_ids = strings + 4 * len(types)
    classes = type_ids + 4 * len(types)
    data = classes + 32 * len(definitions)
    blob = bytearray(data)
    blob[:8] = b"dex\n039\0"
    struct.pack_into("<II", blob, 36, 112, 0x12345678)
    struct.pack_into("<4I", blob, 56, len(types), strings, len(types), type_ids)
    struct.pack_into("<II", blob, 96, len(definitions), classes)
    for i, descriptor in enumerate(types):
        struct.pack_into("<I", blob, strings + 4 * i, len(blob))
        struct.pack_into("<I", blob, type_ids + 4 * i, i)
        blob.extend(bytes([len(descriptor)]) + descriptor.encode() + b"\0")
    for i, index in enumerate(definitions):
        struct.pack_into("<I", blob, classes + 32 * i, index)
    struct.pack_into("<I", blob, 32, len(blob))
    return bytes(blob)


def libraries():
    names = (JNI + method for method in ("start", "resize", "upload", "frame", "stop"))
    payload = b"\0" + b"\0".join(name.encode() for name in names) + b"\0"
    return {f"lib/{abi}/libmir.so": payload for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")}


class MirApkTest(unittest.TestCase):
    def check(self, entries, expect="mir", extra=()):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp, "input.apk")
            with zipfile.ZipFile(path, "w") as archive:
                for name, payload in entries.items():
                    archive.writestr(name, payload)
            return subprocess.run([sys.executable, "-B", SCRIPT, "--expect", expect, *extra, path],
                                  text=True, capture_output=True)

    def test_definitions_in_other_dex_resolve_array_references(self):
        entries = {"classes.dex": dex([BRIDGE, "[[" + RECOVERY, "Ljava/lang/Object;", APP], [0, 3]),
                   "classes10.dex": dex([RECOVERY], [0]), **libraries()}
        result = self.check(entries)
        self.assertEqual(result.returncode, 0, result.stderr)
        del entries["classes10.dex"]
        entries["assets/unused.dex"] = dex([RECOVERY], [0])
        result = self.check(entries)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(RECOVERY, result.stderr)

    def test_cluster_clients_require_all_six_native_methods_in_each_library(self):
        entries = {"classes.dex": dex([BRIDGE, "Lbes/max/mir/MirClusterIndex;"], [0, 1]), **libraries()}
        result = self.check(entries)
        self.assertNotEqual(0, result.returncode)
        for name in ("Create", "Replace", "Query", "Members", "ReleaseResult", "Destroy"):
            self.assertEqual(4, result.stderr.count("MirJni_cluster" + name))

    def test_each_abi_requires_library_and_exact_jni_names(self):
        entries = {"classes.dex": dex([BRIDGE], [0]), **libraries()}
        del entries["lib/x86/libmir.so"]
        name = "lib/armeabi-v7a/libmir.so"
        entries[name] = entries[name].replace(b"_resize\0", b"_resizeSurface\0")
        result = self.check(entries)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("lib/x86/libmir.so", result.stderr)
        self.assertIn(name, result.stderr)
        self.assertIn(JNI + "resize", result.stderr)

    def test_legacy_requires_resolved_bmaps_classes_without_mir_runtime(self):
        entries = {"classes.dex": dex([APP], [0])}
        self.assertEqual(self.check(entries, "legacy").returncode, 0)
        self.assertNotEqual(self.check(entries).returncode, 0)
        for extra in ({"classes2.dex": dex([BRIDGE], [0])}, {"classes2.dex": dex([RECOVERY], [0])}, libraries()):
            self.assertNotEqual(self.check(entries | extra, "legacy").returncode, 0)
        entries["classes2.dex"] = dex(["[Lbes/max/bmaps/Missing;"], [])
        self.assertIn("Lbes/max/bmaps/Missing;", self.check(entries, "legacy").stderr)

    def test_invalid_or_absent_dex_fails_with_diagnostic(self):
        for entries in ({}, {"classes.dex": b"not a dex"}):
            result = self.check(entries, "legacy")
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("classes.dex", result.stderr)
            self.assertNotIn("Traceback", result.stderr)

    def test_single_abi_candidate_rejects_reference_classes_or_lab_leakage(self):
        options = ("--abi", "arm64-v8a", "--media", "standard")
        entries = {"classes.dex": dex([APP, BRIDGE], [0, 1]),
                   "lib/arm64-v8a/libmir.so": libraries()["lib/arm64-v8a/libmir.so"]}
        self.assertEqual(self.check(entries, extra=options).returncode, 0)
        entries["assets/composeResources/test/files/lab/map.png"] = b"map"
        self.assertIn("lab media", self.check(entries, extra=options).stderr)
        options = ("--abi", "arm64-v8a", "--media", "lab")
        self.assertEqual(self.check(entries, extra=options).returncode, 0)
        entries["classes2.dex"] = dex(["Lovh/plrapps/mapcompose/MapState;"], [0])
        self.assertIn("reference renderer", self.check(entries, extra=options).stderr)

    def test_standard_rejects_diagnostic_code_with_no_media(self):
        diagnostic = "Lbes/max/bmaps/feature/viewer/lab/MirLabAtlas;"
        entries = {"classes.dex": dex([BRIDGE, APP, diagnostic], [0, 1, 2]), **libraries()}
        self.assertIn("lab code", self.check(entries, extra=("--media", "standard")).stderr)

    def test_standard_allows_stub_but_rejects_other_lab_classes(self):
        prefix = "Lbes/max/bmaps/feature/viewer/lab/"
        names = [BRIDGE, APP, prefix + "MirLabKt;"]
        entries = {"classes.dex": dex(names, [0, 1, 2]), **libraries()}
        options = ("--media", "standard")
        self.assertEqual(self.check(entries, extra=options).returncode, 0)
        entries["classes2.dex"] = dex([prefix + "MirLabBenchmark;"], [0])
        self.assertIn("lab code", self.check(entries, extra=options).stderr)
