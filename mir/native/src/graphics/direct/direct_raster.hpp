/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "direct_vulkan_frame.hpp"
#include <mir/graphics/bgfx/bgfx_raster.h>
#include <cmath>
#include <vector>

namespace mir::direct {

using TileSizes = std::array<VkExtent2D, 64>;

inline VkRect2D rotatedClip(mir_bgfx_clip c, VkExtent2D size, VkSurfaceTransformFlagBitsKHR rotation) {
    const auto w = uint32_t(c.width), h = uint32_t(c.height);
    const int right = int(size.width) - c.x - c.width;
    const int bottom = int(size.height) - c.y - c.height;
    switch (rotation) {
        case VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR: return {{bottom, c.x}, {h, w}};
        case VK_SURFACE_TRANSFORM_ROTATE_180_BIT_KHR: return {{right, bottom}, {w, h}};
        case VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR: return {{c.y, right}, {h, w}};
        default: return {{c.x, c.y}, {w, h}};
    }
}

struct RasterBatch {
    struct Draw { uint32_t slot, first, count; };
    static constexpr size_t capacity = 10000;
    std::vector<Vertex> mesh;
    std::vector<Draw> draws;
    VkRect2D clip{};

    int prepare(const mir_raster_quad* quads, size_t count, uint64_t atlas, mir_bgfx_clip c,
                VkExtent2D size, SurfaceLayout layout, const TileSizes& sizes) {
        mesh.clear();
        draws.clear();
        if ((!quads && count) || count > capacity || c.x < 0 || c.y < 0 || c.width <= 0 || c.height <= 0 ||
            int64_t(c.x) + c.width > size.width || int64_t(c.y) + c.height > size.height) return MIR_BGFX_INVALID;
        clip = rotatedClip(c, size, layout.transform);
        mesh.reserve(count * 6);
        for (size_t i = 0; i < count; ++i) {
            const auto& q = quads[i];
            if (q.slot >= sizes.size()) return MIR_BGFX_INVALID;
            const auto [w, h] = sizes[q.slot];
            if (!w || !h) return MIR_BGFX_RESOURCES;
            const bool page = (atlas >> q.slot) & 1;
            if (page && ((w | h) & 1)) return MIR_BGFX_INVALID;
            if (draws.empty() || draws.back().slot != q.slot)
                draws.push_back({q.slot, uint32_t(mesh.size()), 0});
            draws.back().count += 6;
            for (int j : {0, 2, 4, 0, 4, 6}) {
                auto [x,y] = layout.point(q.xy[j]*2/size.width-1, q.xy[j+1]*2/size.height-1);
                const auto u = q.uv[j], v = q.uv[j+1];
                if (!std::isfinite(x) || !std::isfinite(y) || !std::isfinite(u) || !std::isfinite(v))
                    return MIR_BGFX_INVALID;
                const auto a = q.opacity;
                Vertex vertex{x,y,0,u,v,{a,a,a,a}};
                if (page) {
                    vertex.radiusScale[1] = -1;
                    vertex.bounds[0] = .5f/w;
                    vertex.bounds[1] = .5f/h;
                }
                mesh.push_back(vertex);
            }
        }
        return MIR_BGFX_OK;
    }
};

} // namespace mir::direct
