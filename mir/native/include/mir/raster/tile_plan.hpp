/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/cartography/cartography.hpp>

#include <cstddef>
#include <optional>
#include <span>
#include <vector>

namespace mir {

/// One entry per available level (0..63). Visible bounds are unwrapped and
/// expressed in this level's grid. Coverage is a union of canonical rectangles.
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

struct FallbackTile {
    int level;
    PlannedTile tile;
};

struct TilePlan {
    int level;
    std::vector<PlannedTile> tiles;
    std::size_t work{};
    bool truncated{};
    // Coarser demand in descending level order. Placements can overlap finer
    // imagery. Draw only fragments left uncovered by higher-priority tiles.
    std::vector<FallbackTile> fallbacks{};
};

/// Start at the nearest LOD (ties prefer finer) and descend until one level
/// covers its visible grid. The first level with placements supplies tiles.
/// If none intersect, retain the starting level. A forced level is exclusive.
/// Invalid input or an unavailable forced level returns nullopt.
/// Both limits span all levels. Each rectangle and candidate visited costs one
/// unit, including misses, overlaps and wrapped copies. Only visited coverage
/// is validated. Within a level, visit rectangles in order, columns first.
[[nodiscard]] std::optional<TilePlan> planVisibleTiles(
    std::span<const TileLevelView> levels, double desiredLod,
    std::optional<int> forcedLevel, TilePlanLimits limits);

} // namespace mir
