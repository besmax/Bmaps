# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest
from pathlib import Path


class MirRuntimeNoticeTest(unittest.TestCase):
    def test_application_carries_runtime_notice_without_maven(self):
        root = Path(__file__).resolve().parents[1]
        source = root / 'mir/verification/third-party/android-runtime.txt'
        packaged = root / 'feature/shell/src/commonMain/composeResources/files/third-party/android-runtime.txt'
        self.assertEqual(source.read_bytes(), packaged.read_bytes())
