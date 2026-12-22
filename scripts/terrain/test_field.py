# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from field_scene import decode, grid, sample, clean


class ElevationTest(unittest.TestCase):
    def test_signed_and_fractional_heights(self):
        self.assertEqual(-1.5, decode((127, 254, 128)))
        self.assertEqual(513.25, decode((130, 1, 64)))

    def test_outliers_use_nearby_valid_samples(self):
        self.assertEqual([1, 2, 3, 4], clean([1, -8583, 3, 4], 2, -100, 800))
        with self.assertRaises(ValueError):
            clean([None] * 4, 2, -100, 800)

    def test_grid_is_shared_and_pixel_centred(self):
        heights = grid([0, 0, 10, 10] * 4, 4, 3)
        self.assertEqual([0, 5, 10] * 3, heights)
        self.assertEqual(5, sample(heights, 3, .5, .2))

    def test_sample_uses_northwest_to_southeast_diagonal(self):
        self.assertEqual(5, sample([0, 0, 0, 10], 2, .5, .5))
        self.assertEqual(2, sample([0, 0, 0, 10], 2, .8, .2))
