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


class SceneTest(unittest.TestCase):
    def test_slope_uses_the_same_height_reference_for_roof_and_walls(self):
        from field_scene import solids
        from shapely.geometry import box
        scene = solids([(box(0, 0, 1, 1), 0, 20)], [0, 10, 0, 10], 2, 100, 10)
        self.assertEqual(10, len(scene))
        self.assertEqual({30}, {v[2] for face in scene[:2] for v in face[:3]})
        self.assertEqual({0, 10, 30}, {v[2] for face in scene for v in face[:3]})
        self.assertEqual([], solids([(box(0, 0, 1, 1), 0, 20)], [0]*4, 2, 100, 9))

    def test_gpx_is_trimmed_and_never_joins_segments(self):
        from field_scene import trace
        def segment(y):
            return '<trkseg>' + ''.join(f'<trkpt lat="{y}" lon="{i/1000}"/>' for i in range(50)) + '</trkseg>'
        data = ('<gpx><trk>'+segment(1)+segment(2)+'</trk></gpx>').encode()
        route = trace(data, lambda x, y: (x, y/10), 1000)
        self.assertEqual(1, len(set(y for x, y in route)))
        self.assertGreater(route[0][0], 0)
        self.assertLess(route[-1][0], .049)
        with self.assertRaises(ValueError):
            trace(data, lambda x, y: (2, 2), 1000)


class PacketTest(unittest.TestCase):
    def test_packet_preserves_xyz_and_uses_big_endian(self):
        import struct
        from pack import packet
        body = packet(8709, 5743, 5000, [0]*1369, [], [(.2,.3), (.4,.6)], [b'png']*9)
        self.assertEqual((b'MIR1', 8709, 5743, 5000., 0, 2), struct.unpack('>4siifii', body[:24]))
        self.assertTrue(body.endswith(b'\x00\x00\x00\x03png'))
        with self.assertRaises(ValueError):
            packet(0, 0, 5000, [], [], [], [])
