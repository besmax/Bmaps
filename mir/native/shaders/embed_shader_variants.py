# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Embed the offline fixture shader program in a single C++ translation unit."""

import argparse
from pathlib import Path


BACKENDS = ("Vulkan", "Gles", "Metal")
PREAMBLE = """/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

// Generated from the bgfx fixture shaders.
#include <mir/bgfx_shaders.hpp>

namespace mir::bgfx_shaders {
namespace {
"""


def shader_array(name, path):
    data = path.read_bytes()
    if not data:
        raise ValueError(f"Empty shader file {path}")
    lines = [f"constexpr std::uint8_t {name}[] = {{"]
    for offset in range(0, len(data), 12):
        line = ", ".join(f"0x{byte:02x}" for byte in data[offset:offset + 12])
        lines.append(f"    {line},")
    lines.append("};\n")
    return "\n".join(lines)


def embed(variants, output):
    lines = [PREAMBLE]
    for backend in BACKENDS:
        for stage in ("vs", "fs"):
            stem = backend.lower()
            lines.append(shader_array(f"{stem}_{stage}", variants / f"fixture.{stem}.{stage}.bin"))

    lines.extend(["} // namespace", "", "ProgramShaders fixture(Backend backend) noexcept {",
                  "    switch (backend) {"])
    for backend in BACKENDS:
        stem = backend.lower()
        lines.append(f"    case Backend::{backend}: return {{{stem}_vs, {stem}_fs}};")
    lines.extend(["    }", "    return {};", "}", "", "} // namespace mir::bgfx_shaders", ""])

    temporary = output.with_suffix(".cpp.tmp")
    temporary.write_bytes("\n".join(lines).encode("utf-8"))
    temporary.replace(output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("variants", type=Path)
    parser.add_argument("output", type=Path)
    arguments = parser.parse_args()
    embed(arguments.variants, arguments.output)
