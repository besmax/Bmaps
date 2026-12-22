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


class BuildingsTest(unittest.TestCase):
    def test_courtyard_has_no_roof_or_internal_diagonal_walls(self):
        from field_scene import faces
        from shapely.geometry import Polygon
        shape = Polygon([(0, 0), (4, 0), (4, 4), (0, 4)], [[(1, 1), (2, 1), (2, 2), (1, 2)]])
        roofs, edges = faces(shape)
        self.assertAlmostEqual(15, sum(Polygon(r).area for r in roofs))
        self.assertTrue(all(shape.covers(Polygon(r)) for r in roofs))
        self.assertEqual(8, len(edges))

    def test_join_buffers_and_ignore_hidden_parts(self):
        from field_scene import buildings
        from shapely.geometry import box
        parts = [({'render_height': 30}, box(0, 0, 2, 2)),
                 ({'render_height': 30}, box(1, 0, 3, 2)),
                 ({'render_height': 60, 'hide_3d': True}, box(5, 5, 6, 6))]
        joined = list(buildings(parts))
        self.assertEqual(1, len(joined))
        self.assertEqual(6, joined[0][0].area)
