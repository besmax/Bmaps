/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/cartography.hpp>

#include <cstddef>
#include <optional>
#include <span>
#include <vector>

namespace mir {

// One entry per available level (0..63). Visible bounds are unwrapped and
// expressed in this level's grid. Coverage is a union of canonical rectangles.
struct TileLevelView {
    int level;
    TileMatrix matrix;
    TileBounds visible;
    std::span<const TileBounds> coverage;
};

struct PlannedTile {
    TileAddress raw;
    TileAddress canonical;
    TileDimensions dimensions;
};

struct TilePlanLimits {
    std::size_t maxTiles;
    std::size_t maxWork;
};

struct TilePlan {
    int level;
    std::vector<PlannedTile> tiles;
    std::size_t work{};
    bool truncated{};
};

// Select the nearest available LOD (ties prefer finer) or require an exact
// forced level. Invalid input or an unavailable forced level returns nullopt.
// Each visited rectangle and each candidate, even an overlap or wrapped copy,
// costs one unit. Only visited coverage is validated. A truncated plan is a
// prefix in coverage order, then column-major order within each rectangle.
[[nodiscard]] std::optional<TilePlan> planVisibleTiles(
    std::span<const TileLevelView> levels, double desiredLod,
    std::optional<int> forcedLevel, TilePlanLimits limits);

} // namespace mir
