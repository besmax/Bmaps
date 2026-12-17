/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <limits>
#include <optional>
#include <span>
#include <vector>

namespace mir {

// Tightly packed, top-down premultiplied RGBA8 at one source level.
struct RgbaTileView {
    int width{}, height{};
    std::span<const std::uint8_t> rgba;
};

struct TileNeighbors {
    std::optional<RgbaTileView> left, right, top, bottom;
    std::optional<RgbaTileView> topLeft, topRight, bottomLeft, bottomRight;
};

struct BorderedTile {
    int width, height;
    std::vector<std::uint8_t> rgba;
    // Normalized inner boundaries in a top-down texture, before any backend flip.
    float u0, v0, u1, v1;
};

/// Edge neighbors must span the shared edge. Missing edges extrude the center.
/// Missing diagonals extend the horizontal neighbor, then vertical, then center.
inline std::optional<BorderedTile> makeTileBorder(RgbaTileView center,
                                                  const TileNeighbors& n = {}) {
    constexpr int maxInner = std::numeric_limits<int>::max() - 2;
    auto valid = [](RgbaTileView tile) {
        return tile.width > 0 && tile.height > 0 &&
               tile.rgba.size() % 4 == 0 &&
               tile.rgba.size() / 4 % tile.width == 0 &&
               tile.rgba.size() / 4 / tile.width == static_cast<std::size_t>(tile.height);
    };
    if (!valid(center) || center.width > maxInner || center.height > maxInner)
        return std::nullopt;
    for (const auto* neighbor : {&n.left, &n.right, &n.top, &n.bottom,
                                 &n.topLeft, &n.topRight, &n.bottomLeft, &n.bottomRight}) {
        if (*neighbor && !valid(**neighbor)) return std::nullopt;
    }
    if ((n.left && n.left->height != center.height) ||
        (n.right && n.right->height != center.height) ||
        (n.top && n.top->width != center.width) ||
        (n.bottom && n.bottom->width != center.width)) return std::nullopt;

    const int w = center.width + 2, h = center.height + 2;
    BorderedTile out{w, h, {}, 1.f / w, 1.f / h, float(w - 1) / w, float(h - 1) / h};
    if (out.rgba.max_size() / 4 / w < static_cast<std::size_t>(h)) return std::nullopt;
    out.rgba.resize(static_cast<std::size_t>(w) * h * 4);
    auto pixel = [](RgbaTileView tile, int x, int y) {
        return tile.rgba.data() + (static_cast<std::size_t>(y) * tile.width + x) * 4;
    };
    for (int y = 0; y < h; ++y) {
        const bool top = y == 0, bottom = y == h - 1;
        RgbaTileView strip = center;
        int sy = std::clamp(y - 1, 0, center.height - 1);
        if (top && n.top) {
            strip = *n.top;
            sy = strip.height - 1;
        } else if (bottom && n.bottom) {
            strip = *n.bottom;
            sy = 0;
        }
        auto row = out.rgba.data() + static_cast<std::size_t>(y) * w * 4;
        std::copy_n(pixel(strip, 0, sy), static_cast<std::size_t>(center.width) * 4, row + 4);
        for (bool left : {true, false}) {
            const auto& side = left ? n.left : n.right;
            const auto& diagonal = top ? (left ? n.topLeft : n.topRight)
                                       : (left ? n.bottomLeft : n.bottomRight);
            auto src = pixel(strip, left ? 0 : strip.width - 1, sy);
            if ((top || bottom) && diagonal) {
                src = pixel(*diagonal, left ? diagonal->width - 1 : 0,
                            top ? diagonal->height - 1 : 0);
            } else if (side) {
                src = pixel(*side, left ? side->width - 1 : 0,
                            std::clamp(y - 1, 0, center.height - 1));
            }
            std::copy_n(src, 4, row + static_cast<std::size_t>(left ? 0 : w - 1) * 4);
        }
    }
    return out;
}

} // namespace mir
