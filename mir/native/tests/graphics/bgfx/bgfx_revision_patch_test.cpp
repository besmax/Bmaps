/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/bgfx/bgfx_revision_patch.hpp"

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

void checkGpuMarker() {
    mir_bgfx_plan p{};
    p.camera.pixels_per_unit = 1;
    p.marker_radius = 10;
    p.marker_x = 92.25f;
    p.marker_y = 76.75f;
    assert(!plan(p, 321, 160).gpuMarker);
    p.gpu_marker = 1;
    for (int step = 0; step < 2; ++step) {
        const auto frame = plan(p, 321, 160);
        const auto& disc = frame.draws[2];
        assert(disc.texture == Texture::Disc && disc.blend);
        assert(disc.r == 0 && disc.g == 255 && disc.b == 255 && disc.a == 255);
        assert(disc.left == p.marker_x - 10 && disc.right == p.marker_x + 10);
        assert(disc.top == p.marker_y - 10 && disc.bottom == p.marker_y + 10);
        assert(frame.gpuMarker);
        const auto& marker = *frame.gpuMarker;
        assert(marker.texture == Texture::GpuMarker && marker.blend);
        assert(marker.r == 255 && marker.g == 255 && marker.b == 255 && marker.a == 255);
        assert(marker.left == p.marker_x - 32 && marker.right == p.marker_x + 32);
        assert(marker.top == p.marker_y - 42 && marker.bottom == p.marker_y + 22);
        p.marker_x += 41.5f;
        p.marker_y -= 12.25f;
    }
    p.marker_radius = 0;
    assert(!plan(p, 321, 160).gpuMarker);

    int white = 0;
    for (int y = 0; y < 64; ++y) {
        for (int x = 0; x < 64; ++x) {
            const auto pixel = gpuMarkerPixel(x, y);
            const double dx = x - 31.5, dy = y - 41.5;
            const double radius = std::hypot(dx, dy);
            if (radius >= 14 && radius < 18) {
                assert(pixel.r == 255 && pixel.g == 0 && pixel.b == 255 && pixel.a == 255);
            } else if (pixel.a) {
                assert(pixel.r == 255 && pixel.g == 255 && pixel.b == 255 && pixel.a == 255);
                assert(std::abs(dx) < 8 && dy < -20 && dy > -40);
                ++white;
            }
        }
    }
    assert(white > 80);
    assert(gpuMarkerPixel(32, 10).a == 0);
    assert(gpuMarkerPixel(37, 10).a == 255 && gpuMarkerPixel(26, 10).a == 255);
    assert(gpuMarkerPixel(32, 19).a == 255 && gpuMarkerPixel(37, 19).a == 0);
}

void checkPinBase() {
    mir_bgfx_plan p{};
    p.camera.pixels_per_unit = 1;
    p.marker_radius = 10;
    p.base_marker = 1;
    for (float x : {92.25f, 130.75f}) {
        p.marker_x = x;
        p.marker_y = x - 12.5f;
        const auto frame = plan(p, 321, 160);
        assert(frame.gpuMarker);
        const auto& pin = *frame.gpuMarker;
        assert((pin.left + pin.right) / 2 == x && pin.bottom == p.marker_y);
        assert(pin.texture == Texture::GpuMarker);
        const int edge = int(pin.uv[2].v * textureEdge);
        assert(edge == 21 && pin.bottom - pin.top == edge);
        assert(gpuMarkerPixel(32, edge - 1).a == 255);
        assert(gpuMarkerPixel(32, edge).a == 0);
    }
}

int main() {
    checkPinBase();
    checkGpuMarker();
    checkBatch(240, 100, true, 4);
    checkBatch(239, 100, true, 3);
    checkBatch(240, 99, true, 3);
    checkBatch(240, 100, false, 3);
    checkCells(240, 12, 0, "RG" "00000000" "00000000" "00000000" "00000000" "10");
    checkCells(321, 52, 0x7f123456LL, "RG" "00010010" "00110100" "01010110" "01110000" "10");
    checkCells(241, 12, 0xffffff, "RG" "11111111" "11111111" "11111111" "11111111" "10");
}
