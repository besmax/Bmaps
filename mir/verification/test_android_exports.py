# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import re
import unittest
from io import BytesIO
from zipfile import ZipFile

from android_abi import EXPORTS, verify_exports, verify_inventory


class AndroidExportsTest(unittest.TestCase):
    def test_mobile_contract_rejects_leaks_and_missing_bindings(self):
        lines = EXPORTS.read_text().splitlines()
        names = set(lines)
        self.assertEqual(lines, sorted(names))
        self.assertEqual(91, len(names))
        self.assertEqual(54, sum(name.startswith("mir_") for name in names))
        self.assertEqual(37, sum(name.startswith("Java_bes_max_mir_") for name in names))
        verify_exports("arm64-v8a", names)
        for extra in ("__cxa_throw", "_ZN4bgfx4initEv", "mir_private", "Java_bes_max_mir_sample_start"):
            with self.subTest(extra=extra), self.assertRaisesRegex(ValueError, "unexpected 1.*" + re.escape(extra)):
                verify_exports("x86", names | {extra})
        for required in ("mir_session_create", "Java_bes_max_mir_MirJni_protocol"):
            with self.subTest(required=required), self.assertRaisesRegex(ValueError, required):
                verify_exports("arm64-v8a", names - {required})

    def test_stray_native_dependency(self):
        with ZipFile(BytesIO(), "w") as archive:
            for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
                archive.writestr(f"jni/{abi}/libmir.so", b"")
            verify_inventory(archive)
            archive.writestr("jni/x86/libc++_shared.so", b"")
            with self.assertRaisesRegex(ValueError, "inventory"):
                verify_inventory(archive)
