# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

import notices


class GraphicsTermsTest(unittest.TestCase):
    def test_graphics_terms_include_file_level_attribution(self):
        folder = notices.MIR / 'sample-assets/third-party/bgfx'
        dtoa = (folder / 'bx.txt').read_text()
        self.assertIn('Copyright (C) 2014 Milo Yip', dtoa)
        self.assertIn('Permission is hereby granted, free of charge', dtoa)
        self.assertIn('OTHER DEALINGS IN', dtoa)
        self.assertIn('Copyright 2011-2025 Attila Kocsis', (folder / 'bgfx.txt').read_text())

    def test_runtime_notice_keeps_llvm_and_android_sources(self):
        text = (notices.MIR / 'verification/third-party/android-runtime.txt').read_text()
        unwind, android = text.split('Android startup code and supporting headers')
        self.assertEqual(4, unwind.count('---- LLVM Exceptions'))
        self.assertTrue(unwind.strip().endswith('DEALINGS IN\nTHE SOFTWARE.'))
        self.assertEqual(7, android.count('https://github.com/aosp-mirror/platform_bionic/'))
        self.assertIn('The Regents of the University of California', android)
        self.assertIn('Apache License, Version 2.0', android)
