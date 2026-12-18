# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise the offline Ninja graph and the actual bgfx containers."""

import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest


MIR = Path(__file__).resolve().parents[1]
BACKENDS = ("vulkan", "gles", "metal")
STAGES = ("vs", "fs")
FILENAMES = {f"fixture.{backend}.{stage}.bin" for backend in BACKENDS for stage in STAGES}

FAKE_SHADERC = """#!/usr/bin/env python3
import json
from pathlib import Path
import sys

args = sys.argv[1:]
if args == ["--version"]:
    print("shaderc, bgfx shader compiler tool, version 1.19.176.")
    sys.exit(0)

def option(name):
    return args[args.index(name) + 1]

source = Path(option("-f"))
product = Path(option("-o"))
record = [source.name, option("--type"), option("--platform"), option("--profile")]
with Path(__file__).with_suffix(".log").open("a") as log:
    log.write(json.dumps(record) + "\\n")
product.write_bytes(json.dumps(record).encode() + source.read_bytes())
"""


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_shader(path, stage):
    data = path.read_bytes()
    if data[:4] != stage + b"SH\x0e":
        raise AssertionError(f"Incorrect bgfx stage or shader container version in {path}")
    header = struct.Struct("<IIIIH")
    input_hash, output_hash, _, _, uniform_count = header.unpack_from(data, 4)
    offset = 4 + header.size
    # In v14, readUniformNum consumes a uint16_t element count.
    uniform_fields_size = struct.calcsize("<BHHHBBH")
    uniforms = set()
    for _ in range(uniform_count):
        name_length = data[offset]
        uniforms.add(data[offset + 1:offset + 1 + name_length].decode())
        offset += 1 + name_length + uniform_fields_size
    size, = struct.unpack_from("<I", data, offset)
    payload = data[offset + 4:offset + 4 + size]
    if not payload or data[offset + 4 + size] != 0:
        raise AssertionError(f"Missing bgfx shader data or terminator in {path}")
    return input_hash, output_hash, uniforms, payload


def spirv_instructions(payload, execution_model):
    magic, version, _, _, schema = struct.unpack_from("<5I", payload)
    if (magic, version, schema) != (0x07230203, 0x00010000, 0):
        raise AssertionError("Expected a SPIR-V 1.0 module")
    offset = 20
    opcodes = set()
    entry_points = set()
    while offset < len(payload):
        word, = struct.unpack_from("<I", payload, offset)
        size, opcode = word >> 16, word & 0xFFFF
        if not size or offset + size * 4 > len(payload):
            raise AssertionError("Invalid SPIR-V instruction length")
        if opcode == 15:
            entry_points.add(struct.unpack_from("<I", payload, offset + 4)[0])
        opcodes.add(opcode)
        offset += size * 4
    if entry_points != {execution_model}:
        raise AssertionError(f"Unexpected SPIR-V entry points {entry_points}")
    return opcodes


class ShaderVariantsTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="mir-m20-test-")
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name)
        self.sources = self.directory / "shader sources"
        original = MIR / "native" / "shaders"
        if original.is_dir():
            shutil.copytree(original, self.sources)
        self.consumer = self.directory / "consumer"
        self.consumer.mkdir()
        (self.consumer / "CMakeLists.txt").write_text(
            'cmake_minimum_required(VERSION 3.22)\n'
            'project(ShaderBundleConsumer LANGUAGES CXX)\n'
            'add_subdirectory("../shader sources" shader-output)\n'
            'add_executable(consumer bgfx_shader_bundle_test.cpp)\n'
            'target_link_libraries(consumer PRIVATE mir_bgfx_shaders)\n'
        )
        shutil.copyfile(MIR / "native/tests/graphics/bgfx/bgfx_shader_bundle_test.cpp",
                        self.consumer / "bgfx_shader_bundle_test.cpp")
        self.build_dir = self.directory / "build"
        self.variants = self.build_dir / "shader-output/variants"
        self.shaderc = self.directory / "fake shaderc"
        self.shaderc.write_text(FAKE_SHADERC)
        self.shaderc.chmod(0o755)
        self.include_dir = self.directory / "bgfx includes"
        self.include_dir.mkdir()
        (self.include_dir / "bgfx_shader.sh").touch()

    def run_command(self, command, success=True):
        result = subprocess.run(command, capture_output=True, text=True, timeout=90)
        if success:
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        else:
            self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        return result.stdout + result.stderr

    def configure(self, digest=None, success=True):
        return self.run_command([
            "cmake", "-S", str(self.consumer), "-B", str(self.build_dir), "-G", "Ninja",
            "-DCMAKE_BUILD_TYPE=Release",
            f"-DMIR_SHADERC={self.shaderc}",
            f"-DMIR_SHADERC_SHA256={digest or sha256(self.shaderc)}",
            f"-DMIR_BGFX_SHADER_INCLUDE={self.include_dir}",
        ], success)

    def build(self):
        self.run_command(["cmake", "--build", str(self.build_dir), "--target", "consumer",
                          "--parallel", "3"])
        self.assertEqual({path.name for path in self.variants.glob("*.bin")}, FILENAMES)
        self.run_command([str(self.build_dir / "consumer"), str(self.variants)])

    def test_graph_builds_only_affected_variants(self):
        self.configure()
        self.build()
        log = self.shaderc.with_suffix(".log")
        records = [json.loads(line) for line in log.read_text().splitlines()]
        expected = {
            (f"fixture.{stage}.sc", kind, platform, profile)
            for stage, kind in (("vs", "vertex"), ("fs", "fragment"))
            for platform, profile in (
                ("android", "spirv10-10"), ("android", "300_es"), ("ios", "metal20-11"))
        }
        self.assertCountEqual([tuple(record) for record in records], expected)

        for dependency, affected in (
            (None, set()),
            (self.sources / "fixture.vs.sc", {f"fixture.{b}.vs.bin" for b in BACKENDS}),
            (self.sources / "fixture.fs.sc", {f"fixture.{b}.fs.bin" for b in BACKENDS}),
            (self.sources / "fixture.varying.def.sc", FILENAMES),
            (self.include_dir / "bgfx_shader.sh", FILENAMES),
            (self.shaderc, FILENAMES),
            (None, {"fixture.gles.fs.bin"}),
        ):
            with self.subTest(dependency=dependency, affected=affected):
                before = {name: (self.variants / name).stat().st_mtime_ns for name in FILENAMES}
                if dependency is not None:
                    self.assertTrue(dependency.is_file(), dependency)
                    dependency.touch()
                elif affected:
                    (self.variants / "fixture.gles.fs.bin").unlink()
                self.build()
                changed = {name for name, time in before.items()
                           if (self.variants / name).stat().st_mtime_ns != time}
                self.assertEqual(changed, affected)

    def test_rejects_mismatched_host_tool_digest(self):
        output = self.configure(digest="0" * 64, success=False)
        self.assertIn("shaderc SHA-256 mismatch", output)

    def test_rejects_mismatched_host_tool_version(self):
        self.shaderc.write_text(FAKE_SHADERC.replace("1.19.176", "1.19.175"))
        output = self.configure(success=False)
        self.assertIn("shaderc version mismatch", output)

    @unittest.skipUnless(os.environ.get("MIR_M20_SHADERC"), "set MIR_M20_SHADERC for real variants")
    def test_real_variants_are_reproducible_bgfx_programs(self):
        self.shaderc = Path(os.environ["MIR_M20_SHADERC"]).resolve()
        self.include_dir = Path(os.environ["MIR_M20_BGFX_INCLUDE"]).resolve()
        self.configure()
        self.build()
        for backend in BACKENDS:
            vs = read_shader(self.variants / f"fixture.{backend}.vs.bin", b"V")
            fs = read_shader(self.variants / f"fixture.{backend}.fs.bin", b"F")
            self.assertEqual(vs[0], 0)
            self.assertNotEqual(vs[1], 0)
            self.assertEqual(vs[1], fs[0])
            self.assertIn("u_modelViewProj", vs[2])
            self.assertIn("s_tex", fs[2])
            if backend == "vulkan":
                self.assertTrue({144, 145} & spirv_instructions(vs[3], 0))
                self.assertTrue({87, 133} <= spirv_instructions(fs[3], 4))
            elif backend == "gles":
                self.assertIn(b"gl_Position", vs[3])
                for attribute in (b"a_position", b"a_texcoord0", b"a_color0",
                                  b"a_texcoord1", b"a_texcoord2", b"a_texcoord3"):
                    self.assertIn(attribute, vs[3])
                self.assertRegex(fs[3], rb"texture\s*\(")
                self.assertIn(b"*", fs[3])
            else:
                self.assertIn(b"metal_stdlib", vs[3])
                self.assertIn(b"metal_stdlib", fs[3])
                self.assertRegex(vs[3], rb"vertex\s+\w+\s+xlatMtlMain")
                self.assertRegex(fs[3], rb"fragment\s+\w+\s+xlatMtlMain")
                self.assertIn(b".sample(", fs[3])
                self.assertIn(b"*", fs[3])

        expected = {name: sha256(self.variants / name) for name in FILENAMES}
        self.build_dir = self.directory / "clean build"
        self.variants = self.build_dir / "shader-output/variants"
        self.configure()
        self.build()
        self.assertEqual({name: sha256(self.variants / name) for name in FILENAMES}, expected)


if __name__ == "__main__":
    unittest.main()
