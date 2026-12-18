/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <stdint.h>

namespace mir::reference {

struct Pixel { uint8_t r, g, b, a; };

struct Vertex {
    float x, y, z, u, v;
    uint8_t r, g, b, a;
    float localX = 0, localY = 0, halfWidth = 0, halfHeight = 0;
    float radius = 0, scale = 0;
    float minU = 0, minV = 0, maxU = 0, maxV = 0;
};

} // namespace mir::reference
