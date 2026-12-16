/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../src/bgfx_revision_patch.hpp"

#include <array>
#include <cassert>
#include <cmath>
#include <string_view>

using namespace mir::reference;

void checkCells(int width, int left, int64_t revision, std::string_view colors) {
    constexpr int height = 100;
    std::array<Vertex, 216> vertices{};
    writeRevisionPatch(reinterpret_cast<uint8_t*>(vertices.data()), width, height, revision);
    assert(colors.size() == 36);
    constexpr int dx[] = {0, 6, 6, 0, 6, 0};
    constexpr int y[] = {12, 12, 24, 12, 24, 24};
    for (size_t i = 0; i < colors.size(); ++i) {
        const char color = colors[i];
        for (size_t j = 0; j < 6; ++j) {
            const Vertex& v = vertices[6 * i + j];
            assert(std::abs((v.x + 1) * width / 2 - (left + 6 * int(i) + dx[j])) < 0.001);
            assert(std::abs((1 - v.y) * height / 2 - y[j]) < 0.001);
            assert(v.r == ((color == 'R' || color == '1') ? 255 : 0));
            assert(v.g == ((color == 'G' || color == '1') ? 255 : 0));
            assert(v.b == (color == '1' ? 255 : 0) && v.a == 255);
        }
    }
}

void checkBatch(int width, int height, bool enabled, unsigned draws) {
    uint64_t owner = 0;
    assert(mir_bgfx_start(MIR_BGFX_NOOP, nullptr, width, height, &owner) == MIR_BGFX_OK);
    mir_camera_snapshot camera{};
    camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    camera.revision = 42;
    camera.pixels_per_unit = 1;
    mir_bgfx_plan p{owner, 7, 0xffffff, camera, {0, 0, width, height}, 40, 50, 10};
    assert(p.revision_patch == 0);
    if (enabled) p.revision_patch = 1;
    for (int i = 0; i < 2; ++i) assert(mir_bgfx_frame(owner, &p, 1) == MIR_BGFX_OK);
    assert(bgfx::getStats()->numDrawCallsPeak == draws);
    assert(mir_bgfx_stop(owner) == MIR_BGFX_OK);
}

int main() {
    checkBatch(240, 100, true, 4);
    checkBatch(239, 100, true, 3);
    checkBatch(240, 99, true, 3);
    checkBatch(240, 100, false, 3);
    checkCells(240, 12, 0, "RG" "00000000" "00000000" "00000000" "00000000" "10");
    checkCells(321, 52, 0x7f123456LL, "RG" "00010010" "00110100" "01010110" "01110000" "10");
    checkCells(241, 12, 0xffffff, "RG" "11111111" "11111111" "11111111" "11111111" "10");
}
