# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from check_mir_lab_assets import check_normal


class TerrainProfileTest(unittest.TestCase):
    def test_relative_paths_and_other_scenes_are_also_private(self):
        for path in ('files/terrain/innsbruck.bin', 'assets/files/terrain/other.bin'):
            self.assertTrue(check_normal([path], lambda _: b''))
