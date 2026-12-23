# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

import notices


class RuntimeSectionsTest(unittest.TestCase):
    def test_runtime_sections_preserve_full_upstream_terms(self):
        text = (notices.MIR / 'verification/third-party/android-runtime.txt').read_text()
        headings = [f'{name} (NDK NOTICE.toolchain)' for name in ('compiler_rt', 'libc++', 'libc++abi')]
        for title, following in zip(headings, headings[1:] + ['libunwind\n']):
            block = text.split(title + '\n', 1)[1].split('\n' + following, 1)[0].strip()
            with self.subTest(title=title):
                self.assertTrue(block.startswith('=' * 78 + '\nThe LLVM Project is under'))
                self.assertEqual(1, block.count('---- LLVM Exceptions'))
                self.assertIn('The above copyright notice and this permission notice', block)
                self.assertTrue(block.endswith('DEALINGS IN\nTHE SOFTWARE.'))
