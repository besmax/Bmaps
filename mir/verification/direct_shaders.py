# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Generate direct graphics shader inputs on the pinned macOS host."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile


ROOT = Path(__file__).resolve().parents[1]
NDK = "28.2.13676358"
GLSLC = "63da7bd4a7086bfb448e2c3d74af167f80204937bf3b440c5c99eeb76ee9b8b6"
VALIDATOR = "d7716427a7e19074b7b435237742107b461572e63387ac1697df35fb4945b392"
CROSS = "2fa7cdbe504c35b01fb325f6147cbb97ddc0552f9f3ee47270f199774b5a9acf"


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def interface(items):
    result = {}
    for item in items:
        location = item["location"]
        require(location not in result and "array" not in item, "unsupported varying layout")
        result[location] = (item.get("name"), item["type"])
    return result


def bindings(vertex, fragment):
    common = {"types", "inputs", "outputs", "entryPoints"}
    require(not (set(vertex) - common - {"ubos"} or set(fragment) - common - {"textures"}),
            "unsupported shader resources")
    require(interface(vertex["outputs"]) == interface(fragment["inputs"]), "varying mismatch")
    camera, = vertex["ubos"]
    image, = fragment["textures"]
    require(camera["name"] == "Camera" and camera["block_size"] == 64, "invalid camera")
    require(image["name"] == "s_tex" and image["type"] == "sampler2D", "invalid texture")
    slots = {}
    for resource in (camera, image):
        slot = resource["binding"]
        require(resource["set"] == 0 and 0 <= slot < 8 and slot not in slots.values()
                and "array" not in resource, "invalid binding")
        slots[resource["name"]] = slot
    return slots


def verify_vertex_inputs(attributes):
    expected = [
        ("a_position", "vec3"), ("a_texcoord0", "vec2"), ("a_color0", "vec4"),
        ("a_texcoord1", "vec4"), ("a_texcoord2", "vec2"), ("a_texcoord3", "vec4"),
    ]
    require(interface(attributes) == dict(enumerate(expected)), "vertex format mismatch")


def verify_sources(sources, slots):
    camera, image = slots["Camera"], slots["s_tex"]
    require("layout(std140) uniform Camera" in sources["vert.gles"], "GLES camera block mismatch")
    require("sampler2D s_tex;" in sources["frag.gles"], "GLES sampler mismatch")
    require(f"camera [[buffer({camera})]]" in sources["vert.metal"], "Metal camera mismatch")
    require(f"s_tex [[texture({image})]]" in sources["frag.metal"] and
            f"s_texSmplr [[sampler({image})]]" in sources["frag.metal"], "Metal texture mismatch")


def compile_cross(target):
    cache = Path(os.environ.get("MIR_DEPS_DIR", ROOT / "build/deps"))
    source = cache / "bgfx-src/bgfx/3rdparty/spirv-cross"
    digest = hashlib.sha256()
    for path in sorted(source.iterdir()):
        if path.suffix in (".hpp", ".h", ".cpp"):
            digest.update(path.name.encode() + b"\0" + path.read_bytes())
    require(digest.hexdigest() == CROSS, "unexpected SPIRV-Cross sources")
    files = ["main.cpp"] + ["spirv_" + name + ".cpp" for name in
             ("cfg", "cpp", "cross", "cross_parsed_ir", "cross_util", "glsl", "hlsl", "msl", "parser", "reflect")]
    subprocess.run(["clang++", "-std=c++17", "-I.", *files, "-o", target], cwd=source, check=True)


def generate(out, cross):
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
    tools = sdk / "ndk" / NDK / "shader-tools/darwin-x86_64"
    for tool, digest in (("glslc", GLSLC), ("spirv-val", VALIDATOR)):
        require(hashlib.sha256((tools / tool).read_bytes()).hexdigest() == digest, "unexpected " + tool)
    stages = {}
    for stage in ("vert", "frag"):
        source = ROOT / "native/shaders" / ("direct." + stage)
        binary = out / (stage + ".spv")
        subprocess.run([tools / "glslc", "--target-env=vulkan1.0", source, "-o", binary], check=True)
        subprocess.run([tools / "spirv-val", "--target-env", "vulkan1.0", binary], check=True)
        stages[stage] = json.loads(subprocess.check_output([cross, binary, "--reflect"]))
        subprocess.run([cross, binary, "--es", "--version", "300", "--output", out / (stage + ".gles")], check=True)
        subprocess.run([cross, binary, "--msl", "--msl-ios", "--msl-version", "20100",
                        "--msl-decoration-binding", "--rename-entry-point", "main", "mir_" + stage, stage,
                        "--output", out / (stage + ".metal")], check=True)
    vertex = stages["vert"]
    slots = bindings(vertex, stages["frag"])
    verify_sources({p.name: p.read_text() for p in out.iterdir() if p.suffix in (".gles", ".metal")}, slots)
    block = vertex["types"][vertex["ubos"][0]["type"]]
    require(block["members"] == [dict(name="transform", type="mat4", matrix_stride=16, offset=0)],
            "camera must be one column-major matrix")
    verify_vertex_inputs(vertex["inputs"])
    (out / "layout.json").write_text(json.dumps(stages, indent=2, sort_keys=True) + "\n")
    header = "#pragma once\nnamespace mir::direct {\n"
    for name, slot in slots.items():
        header += f'inline constexpr unsigned {name}Slot = {slot};\n'
    (out / "direct_slots.hpp").write_text(header + "}\n")


def main():
    directory = ROOT / "build/direct"
    directory.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=directory) as work:
        cross = Path(work) / "spirv-cross"
        compile_cross(cross)
        out = Path(work) / "shaders"
        out.mkdir()
        generate(out, cross)
        for path in out.iterdir():
            path.replace(directory / path.name)


if __name__ == "__main__":
    main()
