/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/bgfx_shaders.hpp>

#include <algorithm>
#include <array>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <iterator>
#include <string>
#include <vector>

using mir::bgfx_shaders::Backend;
using mir::bgfx_shaders::fixture;

bool matches(std::span<const std::uint8_t> bytes, const std::filesystem::path& path) {
    std::ifstream file(path, std::ios::binary);
    const std::vector<std::uint8_t> expected(
        (std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    if (expected.empty() || !std::ranges::equal(bytes, expected)) {
        std::cerr << "Embedded bytes differ from " << path << '\n';
        return false;
    }
    return true;
}

int main(int argc, char** argv) {
    if (argc != 2) {
        return 2;
    }
    const std::filesystem::path directory(argv[1]);
    constexpr std::array backends{Backend::Vulkan, Backend::Gles, Backend::Metal};
    constexpr std::array names{"vulkan", "gles", "metal"};
    for (std::size_t i = 0; i < backends.size(); ++i) {
        const auto shaders = fixture(backends[i]);
        const auto repeated = fixture(backends[i]);
        const auto prefix = std::string("fixture.") + names[i];
        if (!matches(shaders.vertex, directory / (prefix + ".vs.bin"))
            || !matches(shaders.fragment, directory / (prefix + ".fs.bin"))
            || shaders.vertex.data() != repeated.vertex.data()
            || shaders.fragment.data() != repeated.fragment.data()) {
            return 1;
        }
    }
    const auto unsupported = fixture(static_cast<Backend>(255));
    return unsupported.vertex.empty() && unsupported.fragment.empty() ? 0 : 1;
}
