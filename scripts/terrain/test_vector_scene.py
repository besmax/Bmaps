# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import struct
import unittest


class VectorSceneTest(unittest.TestCase):
    def test_rectangular_scene_keeps_original_tiles_in_source_order(self):
        from pack import vector_packet
        data = vector_packet(8, 41, 90, 2, 1, 3, 2, [0]*6, [], [b'abc', b'def'])
        self.assertEqual((b'MIR2',8,41,90,2,1,3,2,0), struct.unpack('>4s8i', data[:36]))
        self.assertTrue(data.endswith(b'\x00\x00\x00\x03abc\x00\x00\x00\x03def'))
        with self.assertRaises(ValueError):
            vector_packet(8,255,90,2,1,3,2,[0]*6,[],[b'a',b'b'])
