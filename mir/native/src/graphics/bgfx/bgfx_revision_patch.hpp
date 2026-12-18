/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "bgfx_resources.hpp"

namespace mir::reference {

constexpr uint32_t revisionPatchCells = 36;
constexpr uint32_t revisionPatchVertices = revisionPatchCells * 6;

inline bool showRevisionPatch(const mir_bgfx_plan& plan, uint16_t width, uint16_t height) {
    return plan.revision_patch && width >= 240 && height >= 100;
}

inline void writeRevisionPatch(uint8_t* output, uint16_t width, uint16_t height, int64_t revision) {
    const uint32_t payload = uint32_t(revision) & 0xffffff;
    const uint8_t checksum = uint8_t(payload ^ (payload >> 8) ^ (payload >> 16));
    const uint32_t bits = (payload << 8) | checksum;
    const int origin = width / 2 - 108;
    const float top = 1 - 24.0f / height;
    const float bottom = 1 - 48.0f / height;
    for (uint32_t i = 0; i < revisionPatchCells; ++i) {
        const bool white = i == 34 || (i >= 2 && i <= 33 && ((bits >> (33 - i)) & 1));
        const uint8_t r = (white || i == 0) ? 255 : 0;
        const uint8_t g = (white || i == 1) ? 255 : 0;
        const uint8_t b = white ? 255 : 0;
        const int x = origin + 6 * int(i);
        const float left = 2.0f * x / width - 1;
        const float right = 2.0f * (x + 6) / width - 1;
        const Vertex tl{left, top, 0, 0, 0, r, g, b, 255};
        const Vertex tr{right, top, 0, 0, 0, r, g, b, 255};
        const Vertex br{right, bottom, 0, 0, 0, r, g, b, 255};
        const Vertex bl{left, bottom, 0, 0, 0, r, g, b, 255};
        const Vertex quad[]{tl, tr, br, tl, br, bl};
        std::memcpy(output + i * sizeof(quad), quad, sizeof(quad));
    }
}

} // namespace mir::reference
