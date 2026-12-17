/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>
#include <mir/markers/symbol_motion.hpp>

#include <algorithm>
#include <cmath>
#include <limits>

namespace mir {

struct SymbolBox {
    double left{}, top{}, right{}, bottom{};
    [[nodiscard]] bool valid() const {
        return left < right && top < bottom && std::isfinite(left) && std::isfinite(top)
            && std::isfinite(right) && std::isfinite(bottom);
    }
};

[[nodiscard]] inline uint8_t markerOpacity(const Symbol& symbol) {
    return uint8_t(std::lround(symbol.pose.alpha * 255));
}

[[nodiscard]] inline bool markerExtentVisible(float half, float scale) {
    if (!(scale > 0) || !std::isfinite(scale)) return false;
    const float pixel = 1.f / scale;
    const float padded = half + pixel;
    return std::isfinite(padded) && padded > half && padded > pixel;
}

/// A frame-local symbol with a projected pixel anchor and cached rotation for mapping its local bounds.
struct PlacedSymbol {
    Symbol symbol;
    SymbolBox box;
    LocalPoint anchor;
    double cosine, sine;

    [[nodiscard]] LocalPoint project(LocalPoint local) const {
        return {anchor.x + symbol.pose.scale * (cosine * local.x - sine * local.y),
                anchor.y + symbol.pose.scale * (sine * local.x + cosine * local.y)};
    }

    [[nodiscard]] bool contains(LocalPoint screen) const {
        if (markerOpacity(symbol) == 0 || symbol.pose.scale == 0) return false;
        // Compare axis-aligned edges in screen space to keep even adjacent doubles distinct.
        if (cosine == 0 || sine == 0) {
            const auto first = project({box.left, box.top});
            const auto last = project({box.right, box.bottom});
            const auto between = [](double x, double a, double b) {
                return a < b ? a <= x && x < b : b < x && x <= a;
            };
            return between(screen.x, first.x, last.x) && between(screen.y, first.y, last.y);
        }
        const double dx = screen.x - anchor.x, dy = screen.y - anchor.y;
        const double x = cosine * dx + sine * dy;
        const double y = cosine * dy - sine * dx;
        // Bound the rounding from translating a rotated point to the viewport and back.
        const double error = 4 * std::numeric_limits<double>::epsilon() *
            std::max({std::abs(screen.x), std::abs(screen.y), std::abs(anchor.x), std::abs(anchor.y)});
        const auto inside = [&](double value, double low, double high) {
            return value >= low * symbol.pose.scale - error && value < high * symbol.pose.scale - error;
        };
        return inside(x, box.left, box.right) && inside(y, box.top, box.bottom);
    }
};

} // namespace mir
