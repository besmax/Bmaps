# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import copy
import unittest

from direct_shaders import bindings


class DirectShadersTest(unittest.TestCase):
    def setUp(self):
        self.vertex = dict(ubos=[dict(name="Camera", set=0, binding=0, block_size=64)],
                           outputs=[dict(location=0, type="vec2")])
        self.fragment = dict(textures=[dict(name="s_tex", set=0, binding=1, type="sampler2D")],
                             inputs=copy.deepcopy(self.vertex["outputs"]))

    def test_reflection_supplies_the_slots(self):
        self.fragment["textures"][0]["binding"] = 3
        self.assertEqual(bindings(self.vertex, self.fragment), {"Camera": 0, "s_tex": 3})

    def test_reject_incompatible_layouts(self):
        for target, key, value in (("textures", "set", 1), ("textures", "binding", 0),
                                   ("textures", "type", "samplerCube"), ("inputs", "type", "vec4"),
                                   ("inputs", "location", 2), ("ubos", "block_size", 48)):
            with self.subTest(target=target, key=key), self.assertRaises(ValueError):
                v, f = copy.deepcopy((self.vertex, self.fragment))
                (v if target in v else f)[target][0][key] = value
                bindings(v, f)

    def test_reject_unbound_and_array_resources(self):
        for name in ("ssbos", "push_constants", "separate_images", "images"):
            with self.subTest(resource=name), self.assertRaises(ValueError):
                bindings(self.vertex, dict(self.fragment, **{name: [{}]}))
        self.fragment["textures"][0]["array"] = [2]
        with self.assertRaises(ValueError):
            bindings(self.vertex, self.fragment)

    def test_platform_sources_must_match_reflected_bindings(self):
        from direct_shaders import verify_sources
        sources = {
            "vert.gles": "layout(std140) uniform Camera { mat4 transform; } camera;",
            "frag.gles": "uniform highp sampler2D s_tex;",
            "vert.metal": "constant Camera& camera [[buffer(0)]]",
            "frag.metal": "s_tex [[texture(1)]], sampler s_texSmplr [[sampler(1)]]",
        }
        slots = bindings(self.vertex, self.fragment)
        verify_sources(sources, slots)
        for key in sources:
            with self.subTest(key=key), self.assertRaises(ValueError):
                verify_sources(dict(sources, **{key: ""}), slots)
        with self.assertRaises(ValueError):
            verify_sources(sources, {"Camera": 0, "s_tex": 3})

    def test_equal_width_attributes_must_not_exchange_locations(self):
        from direct_shaders import verify_vertex_inputs
        attributes = [
            {"name": name, "location": i, "type": t}
            for i, (name, t) in enumerate(zip(
                ["a_position", "a_texcoord0", "a_color0", "a_texcoord1", "a_texcoord2", "a_texcoord3"],
                ["vec3", "vec2", "vec4", "vec4", "vec2", "vec4"],
            ))
        ]
        verify_vertex_inputs(attributes)
        attributes[2]["location"], attributes[3]["location"] = 3, 2
        with self.assertRaises(ValueError):
            verify_vertex_inputs(attributes)
