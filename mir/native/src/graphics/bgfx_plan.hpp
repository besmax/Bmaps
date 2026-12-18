/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_coordinator.h>

#include <array>
#include <cmath>
#include <numbers>
#include <optional>

namespace mir::reference {

enum class Texture { Grid, White, Disc, GpuMarker };

constexpr int textureEdge = 64;
constexpr int markerAnchorX = textureEdge / 2;
constexpr int markerAnchorY = 42;

struct UV {
    float u, v;
};

struct Draw {
    Texture texture;
    bool blend;
    uint8_t r, g, b, a;
    float left, top, right, bottom;
    std::array<UV, 4> uv{{{0, 0}, {1, 0}, {1, 1}, {0, 1}}};
};

struct Frame {
    mir_bgfx_clip clip;
    std::array<Draw, 3> draws;
    std::optional<Draw> gpuMarker{};
};

inline Frame plan(const mir_bgfx_plan& p, float width, float height) {
    const auto& c = p.camera;
    const auto angle = std::remainder(c.clockwise_degrees, 360.0) * std::numbers::pi / 180;
    const auto cosine = std::cos(angle), sine = std::sin(angle);
    // Reduce the integer origin before conversion to retain subpixel motion at distant tiles.
    const double x = c.center.tile_x % 64 + c.center.fraction_x;
    const double y = c.center.tile_y % 64 + c.center.fraction_y;
    auto uv = [&](double dx, double dy) {
        return UV{float((x + (dx * cosine + dy * sine) / c.pixels_per_unit) / 64),
                  float((y + (dy * cosine - dx * sine) / c.pixels_per_unit) / 64)};
    };
    const auto w = width / 2, h = height / 2;
    const auto rgb = p.grid_rgb;
    const Draw grid{Texture::Grid, false, uint8_t(rgb >> 16), uint8_t(rgb >> 8), uint8_t(rgb), 255,
                    0, 0, width, height, {{uv(-w, -h), uv(w, -h), uv(w, h), uv(-w, h)}}};
    const Draw overlay{Texture::White, true, 255, 126, 48, 128,
                       w * 0.4f, h * 0.5f, w * 1.6f, h * 1.5f};
    const auto r = p.marker_radius;
    const Draw marker{Texture::Disc, true, 0, 255, 255, 255,
                      p.marker_x - r, p.marker_y - r, p.marker_x + r, p.marker_y + r};
    Frame frame{p.clip, {grid, overlay, marker}};
    if (p.gpu_marker == 1 && r > 0) {
        const float left = p.marker_x - markerAnchorX;
        const float top = p.marker_y - markerAnchorY;
        frame.gpuMarker = Draw{Texture::GpuMarker, true, 255, 255, 255, 255,
                               left, top, left + textureEdge, top + textureEdge};
    }
    if (p.base_marker && r > 0) {
        // Crop the white pin out of the calibration texture, ending just below its last opaque row.
        constexpr float bottom = 21;
        constexpr float v = bottom / textureEdge;
        frame.gpuMarker = Draw{Texture::GpuMarker, true, 255, 255, 255, 255,
                               p.marker_x - markerAnchorX, p.marker_y - bottom,
                               p.marker_x + markerAnchorX, p.marker_y,
                               {{{0, 0}, {1, 0}, {1, v}, {0, v}}}};
    }
    return frame;
}

} // namespace mir::reference
