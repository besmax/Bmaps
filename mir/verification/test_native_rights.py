# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

import candidate
import notices


class NativeRightsTest(unittest.TestCase):
    def test_android_runtime_notices_follow_only_native_binaries(self):
        module = 'mir-android-native'
        entry = 'assets/mir-android-native/android-runtime.txt'
        with tempfile.TemporaryDirectory() as work:
            aar = Path(work) / 'native.aar'
            notices.package_notices(aar, module)
            with ZipFile(aar) as archive:
                self.assertIn(entry, archive.namelist())
                text = archive.read(entry).decode()
                for fragment in ('LLVM Exceptions', 'compiler_rt', 'libc++abi', 'libunwind',
                                 'crtbegin_so.c', 'crtbrand.S', 'All rights reserved'):
                    self.assertIn(fragment, text)
                with ZipFile(Path(work) / 'missing.aar', 'w') as copy:
                    for name in archive.namelist():
                        if name != entry:
                            copy.writestr(name, archive.read(name))
            with self.assertRaises(ValueError):
                notices.verify_notices(Path(work) / 'missing.aar', module)
            for name in ('native-sources.jar', 'native-javadoc.jar'):
                self.assertFalse(any(key.endswith('android-runtime.txt')
                                     for key, _ in notices.notices(Path(name), module)))

    def test_native_source_payload_excludes_probe_fixtures(self):
        with tempfile.TemporaryDirectory() as work:
            jar = Path(work) / 'native-sources.jar'
            candidate.write_archive(jar, [notices.MIR / 'native'])
            with ZipFile(jar) as archive:
                self.assertIn('native/shaders/fixture.vs.sc', archive.namelist())
                self.assertFalse(any(name.startswith('native/tests/') for name in archive.namelist()))
