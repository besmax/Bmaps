# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest


class TextureTest(unittest.TestCase):
    def test_water_holes_reveal_previous_layers(self):
        from pack import textures
        from shapely.geometry import box
        from PIL import Image
        from io import BytesIO
        layers = dict(landcover=[({}, box(0,0,1,1))], landuse=[], park=[], building=[], transportation=[],
                      water=[({}, box(.02,.02,.31,.31).difference(box(.1,.1,.2,.2)))])
        tile = Image.open(BytesIO(next(textures(layers))))
        self.assertEqual(tile.getpixel((5,5)), tile.getpixel((160,160)))
        self.assertNotEqual(tile.getpixel((5,5)), tile.getpixel((80,80)))
