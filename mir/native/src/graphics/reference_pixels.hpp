/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "bgfx_plan.hpp"

namespace mir::reference {

struct Pixel { uint8_t r, g, b, a; };

inline Pixel gpuMarkerPixel(int x, int y) {
    const float dx = x + 0.5f - markerAnchorX;
    const float dy = y + 0.5f - markerAnchorY;
    // Keep a transparent gap between the pin and ring even under bilinear filtering.
    if (dy < -20) {
        const float head = dx * dx + (dy + 32) * (dy + 32);
        const bool tail = dy > -32 && std::abs(dx) * 12 <= (-20 - dy) * 7;
        const bool pin = head >= 3 * 3 && (head < 7 * 7 || tail);
        return {255, 255, 255, uint8_t(pin ? 255 : 0)};
    }
    const float radiusSquared = dx * dx + dy * dy;
    const bool ring = radiusSquared >= 14 * 14 && radiusSquared < 18 * 18;
    return {255, 0, 255, uint8_t(ring ? 255 : 0)};
}

inline void fillTexture(Texture kind, Pixel* pixels, int edge) {
    for (int y = 0; y < edge; ++y) {
        for (int x = 0; x < edge; ++x) {
            Pixel color{255, 255, 255, 255};
            if (kind == Texture::Grid) {
                if (x < 2 || y < 2) color = {125, 165, 190, 255};
                else if ((x < 32) == (y < 32)) color = {39, 72, 94, 255};
                else color = {29, 55, 75, 255};
            } else if (kind == Texture::Disc) {
                const int dx = 2 * x + 1 - edge, dy = 2 * y + 1 - edge;
                if (dx * dx + dy * dy > edge * edge) color.a = 0;
            } else if (kind == Texture::GpuMarker) {
                color = gpuMarkerPixel(x, y);
            }
            pixels[y * edge + x] = color;
        }
    }
}

} // namespace mir::reference
