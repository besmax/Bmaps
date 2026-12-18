# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise the pinned bgfx shader container reader without invoking shaderc."""

from pathlib import Path
import tempfile
import unittest

from test_bgfx_shaders import read_shader


# Handcrafted from shaderc_glsl.cpp's v14 writer and bgfx_p.h's readUniformNum.
V14_FRAGMENT = (
    b"FSH\x0e"
    b"\x78\x56\x34\x12\x01\x00\x00\x80"  # Varying hashes
    b"\x00\x00\x00\x00\x00\x00\x00\x00"  # Raw binding masks
    b"\x02\x00"  # Uniform records
    b"\x06u_tint"
    b"\x02\x00\x01\x00\x00\x00\x01\x00\x00\x00\x00"  # Vec4[256], registers 0–255
    b"\x0bu_biasColor"
    b"\x02\x01\x00\x00\x01\x01\x00\x00\x00\x00\x00"  # Vec4[1], register 256
    b"\x0f\x00\x00\x00"
    b"void main() {}\n"
    b"\x00"
)


class ShaderReaderTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix="mir-m20-reader-")
        self.addCleanup(directory.cleanup)
        self.shader = Path(directory.name) / "fixture.gles.fs.bin"

    def test_reads_v14_uniform_records_and_payload(self):
        self.shader.write_bytes(V14_FRAGMENT)
        self.assertEqual(
            read_shader(self.shader, b"F"),
            (0x12345678, 0x80000001, {"u_tint", "u_biasColor"}, b"void main() {}\n"),
        )

    def test_rejects_an_earlier_container_version(self):
        self.shader.write_bytes(b"FSH\x0d" + V14_FRAGMENT[4:])
        with self.assertRaisesRegex(AssertionError, "Incorrect bgfx stage or shader container version"):
            read_shader(self.shader, b"F")


if __name__ == "__main__":
    unittest.main()
