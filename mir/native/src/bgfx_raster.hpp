/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/bgfx_raster.h>
#include "bgfx_resources.hpp"

namespace mir::raster {

constexpr uint64_t samplerFlags = BGFX_SAMPLER_U_CLAMP | BGFX_SAMPLER_V_CLAMP;
constexpr uint64_t drawState = BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A | BGFX_STATE_BLEND_NORMAL;

inline std::array<reference::Vertex, 6> vertices(const mir_raster_quad& quad, float width, float height) {
    const auto a = quad.opacity;
    auto vertex = [&](size_t i) {
        return reference::Vertex{quad.xy[i] * 2 / width - 1, 1 - quad.xy[i + 1] * 2 / height, 0,
                                 quad.uv[i], quad.uv[i + 1], a, a, a, a};
    };
    return {vertex(0), vertex(2), vertex(4), vertex(0), vertex(4), vertex(6)};
}

} // namespace mir::raster
