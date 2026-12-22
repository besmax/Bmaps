/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "../../camera/perspective.hpp"
#include <mir/graphics/bgfx/bgfx_raster.h>
#include <limits>

namespace mir {

/// Retain world bounds in a common camera grid and a normalized texture
/// rectangle (left, top, right, bottom) across changes in detail and pose.
/// Resolve the resident slot at submission time. Pitch is applied by bgfx.
struct PlanePatch {
    mir_plane_point min, max;
    std::array<float, 4> uv;

    /// Convert to a fresh flat quad without clipping away offscreen corners.
    std::optional<mir_raster_quad> place(const Perspective& view, uint32_t slot, uint8_t opacity) const noexcept {
        if (!(min.tile_x < max.tile_x || (min.tile_x == max.tile_x && min.fraction_x < max.fraction_x)) ||
            !(min.tile_y < max.tile_y || (min.tile_y == max.tile_y && min.fraction_y < max.fraction_y))) return {};
        const auto [l, t, r, b] = uv;
        if (!(l >= 0 && l < r && r <= 1 && t >= 0 && t < b && b <= 1)) return {};
        const mir_plane_point corners[]{
            min, {max.tile_x, min.tile_y, max.fraction_x, min.fraction_y},
            max, {min.tile_x, max.tile_y, min.fraction_x, max.fraction_y}
        };
        mir_raster_quad quad{slot, {}, {l,t,r,t,r,b,l,b}, opacity};
        constexpr double limit = std::numeric_limits<float>::max() * .5;
        for (size_t i = 0; i < 4; ++i) {
            mir_screen_point point;
            if (mir_camera_project(&view.pose(), corners[i], &point) != MIR_OK) return {};
            const double x = point.x + view.width() * .5, y = point.y + view.height() * .5;
            if (x < -limit || x > limit || y < -limit || y > limit) return {};
            quad.xy[2*i] = static_cast<float>(x);
            quad.xy[2*i+1] = static_cast<float>(y);
        }
        return quad;
    }
};

/// Submit a single plane of raster textures on the primary owner thread.
/// Coordinates are top-left physical pixels after bearing and before pitch.
/// The frame must match the full viewport and the owner's active generation.
int submitPlane(uint64_t owner, const PerspectiveFrame& frame, std::span<const mir_raster_quad> tiles);

} // namespace mir
