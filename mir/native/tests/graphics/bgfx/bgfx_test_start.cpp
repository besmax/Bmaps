/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#include <cstdlib>
#include <filesystem>
#include <unistd.h>

namespace fs = std::filesystem;

namespace {
struct TestDirectory {
    std::string path = (fs::temp_directory_path() / "mir-start.XXXXXX").string();
    TestDirectory() { if (!mkdtemp(path.data())) std::abort(); }
    ~TestDirectory() { fs::remove_all(path); }
};
}

// Supply the host preflight for the original M21 tests, including competing starts.
extern "C" int mir_test_start(int backend, void* window, int width, int height, uint64_t* owner) {
    static TestDirectory dir;
    int armed = mir_bgfx_arm((fs::path(dir.path) / "fatal").c_str(), "test");
    if (armed != MIR_BGFX_OK && armed != MIR_BGFX_BUSY) std::abort();
    return mir_bgfx_start(backend, window, width, height, owner);
}
