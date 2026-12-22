/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "../camera/perspective.hpp"
#include <mir/raster/tile_plan.hpp>

namespace mir {

/// Plan a single source level. Express the view in that level's tile grid.
/// Visit canonical coverage through the regular bounded planner, preserving
/// unwrapped placements. Every examined tile costs work, even outside the
/// footprint. Return nullopt if any corner is unrepresentable.
std::optional<TilePlan> planPlaneTiles(const Perspective& view, int level, const TileMatrix& matrix,
                                      std::span<const TileBounds> coverage, TilePlanLimits limits);

} // namespace mir
