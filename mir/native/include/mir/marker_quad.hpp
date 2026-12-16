/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/bgfx_raster.h>
#include <mir/symbol_frame.hpp>

namespace mir {

[[nodiscard]] inline mir_marker_quad markerQuad(const PlacedSymbol& placed, const MarkerClip& clip,
                                                std::uint32_t slot) {
    mir_marker_quad result{};
    result.quad.slot = slot;
    result.quad.opacity = uint8_t(std::lround(placed.symbol.pose.alpha * 255));
    const auto& m = clip.maskBox;
    const auto& b = clip.imageBox;
    result.half_width = float((m.right - m.left) / 2);
    result.half_height = float((m.bottom - m.top) / 2);
    result.radius = float(clip.radius);
    result.scale = float(placed.symbol.pose.scale);
    auto a = clip.atlas();
    result.uv_min[0] = float((a.x + .5) / a.atlasWidth);
    result.uv_min[1] = float((a.y + .5) / a.atlasHeight);
    result.uv_max[0] = float((a.x + a.width - .5) / a.atlasWidth);
    result.uv_max[1] = float((a.y + a.height - .5) / a.atlasHeight);
    for (int i = 0; i < 4; ++i) {
        const LocalPoint local{i == 1 || i == 2 ? b.right : b.left, i >= 2 ? b.bottom : b.top};
        const auto screen = placed.project(local);
        const auto uv = clip.vertexUv(local);
        result.quad.xy[2*i] = float(screen.x);
        result.quad.xy[2*i+1] = float(screen.y);
        result.quad.uv[2*i] = float(uv.x);
        result.quad.uv[2*i+1] = float(uv.y);
        result.local[2*i] = float(local.x - std::midpoint(m.left, m.right));
        result.local[2*i+1] = float(local.y - std::midpoint(m.top, m.bottom));
    }
    return result;
}

} // namespace mir
