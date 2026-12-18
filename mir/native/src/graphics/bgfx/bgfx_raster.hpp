/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <mir/markers/placed_symbol.hpp>
#include "bgfx_resources.hpp"

namespace mir::raster {

constexpr uint64_t samplerFlags = BGFX_SAMPLER_U_CLAMP | BGFX_SAMPLER_V_CLAMP;
constexpr uint64_t drawState = BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A | BGFX_STATE_BLEND_NORMAL;

inline const mir_raster_quad& rasterQuad(const mir_raster_quad& quad) { return quad; }
inline const mir_raster_quad& rasterQuad(const mir_marker_quad& marker) { return marker.quad; }

inline const mir_raster_quad& submissionQuad(const mir_raster_quad& quad) { return quad; }

inline mir_marker_quad submissionQuad(const mir_marker_quad& marker) {
    auto expanded = marker;
    const float pixel = 1.f / marker.scale;
    const float dx = .5f * pixel / marker.local[2];
    const float dy = .5f * pixel / marker.local[5];
    for (size_t i = 0; i < 8; ++i) {
        // In TL, TR, BR, BL order these offsets select the two adjacent corners.
        const auto extend = [=](const float* values) {
            return values[i] + (values[i] - values[i ^ 2]) * dx
                             + (values[i] - values[i ^ 6]) * dy;
        };
        expanded.quad.xy[i] = extend(marker.quad.xy);
        expanded.quad.uv[i] = extend(marker.quad.uv);
    }
    return expanded;
}

inline bool visible(const mir_raster_quad&) { return true; }

inline bool visible(const mir_marker_quad& marker) {
    return markerExtentVisible(marker.local[2], marker.scale) &&
           markerExtentVisible(marker.local[5], marker.scale);
}

inline bool validExpansion(const mir_marker_quad& marker) {
    const auto expanded = submissionQuad(marker);
    for (float value : expanded.quad.xy) if (!std::isfinite(value * 2)) return false;
    for (float value : expanded.quad.uv) if (!std::isfinite(value)) return false;
    return true;
}

inline bool validMask(const mir_marker_quad& marker) {
    for (float value : marker.local) if (!std::isfinite(value)) return false;
    const auto& p = marker.local;
    const float x = p[2], y = p[5];
    if (!(x > 0 && y > 0 && p[0] == -x && p[1] == -y && p[3] == -y &&
          p[4] == x && p[6] == -x && p[7] == y)) return false;
    for (size_t i = 0; i < 2; ++i) {
        if (!(0 <= marker.uv_min[i] && marker.uv_min[i] <= marker.uv_max[i] &&
              marker.uv_max[i] <= 1)) return false;
    }
    return std::isfinite(marker.scale) && marker.scale >= 0 &&
           std::isfinite(marker.half_width) && marker.half_width > 0 &&
           std::isfinite(marker.half_height) && marker.half_height > 0 &&
           marker.radius >= 0 && marker.radius <= marker.half_width && marker.radius <= marker.half_height;
}

inline reference::Vertex vertex(const mir_raster_quad& quad, size_t i, float width, float height) {
    const auto a = quad.opacity;
    return {quad.xy[i] * 2 / width - 1, 1 - quad.xy[i + 1] * 2 / height, 0,
            quad.uv[i], quad.uv[i + 1], a, a, a, a};
}

inline reference::Vertex vertex(const mir_marker_quad& marker, size_t i, float width, float height) {
    auto v = vertex(marker.quad, i, width, height);
    v.localX = marker.local[i];
    v.localY = marker.local[i + 1];
    v.halfWidth = marker.half_width;
    v.halfHeight = marker.half_height;
    v.radius = marker.radius;
    v.scale = marker.scale;
    v.minU = marker.uv_min[0];
    v.minV = marker.uv_min[1];
    v.maxU = marker.uv_max[0];
    v.maxV = marker.uv_max[1];
    return v;
}

template<class Quad>
std::array<reference::Vertex, 6> vertices(const Quad& quad, float width, float height) {
    const auto tl = vertex(quad, 0, width, height);
    const auto tr = vertex(quad, 2, width, height);
    const auto br = vertex(quad, 4, width, height);
    const auto bl = vertex(quad, 6, width, height);
    return {tl, tr, br, tl, br, bl};
}

inline auto vertices(const mir_raster_quad& quad, float width, float height, uint16_t pageWidth, uint16_t pageHeight) {
    auto data = vertices(quad, width, height);
    for (auto& vertex : data) {
        vertex.scale = -1.f;
        vertex.minU = .5f / pageWidth;
        vertex.minV = .5f / pageHeight;
    }
    return data;
}

} // namespace mir::raster
