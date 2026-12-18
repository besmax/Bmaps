/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_coordinator.h>
#include <mir/samples/probe.h>

#include <filesystem>
#include <cstdlib>
#include <unistd.h>

int main() {
    namespace fs = std::filesystem;
    auto pattern = (fs::temp_directory_path() / "mir-owner.XXXXXX").string();
    if (!mkdtemp(pattern.data())) return 1;
    auto start = [&] { return mir_probe_start(pattern.c_str(), 0, nullptr, 64, 64); };
    uint64_t owner = 0;
    if (start() != 0) return 2;
    if (mir_bgfx_start(0, nullptr, 64, 64, &owner) != MIR_BGFX_BUSY || owner) return 3;
    if (mir_probe_frame() != 0) return 4;
    mir_probe_stop();
    if (mir_bgfx_start(0, nullptr, 64, 64, &owner) != 0 || !owner) return 5;
    if (start() != MIR_PROBE_STATE) return 6;
    if (mir_bgfx_stop(owner) != 0) return 7;
    if (start() != 0) return 8;
    mir_probe_stop();
    fs::remove_all(pattern);
}
