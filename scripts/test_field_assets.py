# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from check_mir_lab_assets import check_normal


class FieldAssetsTest(unittest.TestCase):
    def test_normal_profile_rejects_local_field_data(self):
        path = 'assets/composeResources/bmaps.feature.viewer.generated.resources/files/terrain/innsbruck.bin'
        self.assertTrue(check_normal([path], lambda _: b''))
