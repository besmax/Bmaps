/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt.hpp"
#include <mir/raster/tile_cache.hpp>
#include <mir/raster/tile_plan.hpp>
#include <mir/raster/tile_requests.hpp>

namespace mir::mvt {

/// Append unique reads to a mixed frame. Keep the original plan for wrapped placements.
void appendDemand(std::vector<TileDemand>& demands, const std::string& layer, const TilePlan& plan);

/// Use the camera transform at this tile's source level. Preserve buffered vertices.
std::optional<LocalPoint> project(const PlaneTransform& view, const PlannedTile& tile,
                                  Point point, std::uint32_t extent);

struct Publication {
    TileKey key;
    std::vector<Layer> layers;
    std::vector<TileRelease> releases;
};

/// On the session owner, consume one completion and reserve shared cache space.
/// Apply all releases before upload and unpin id when in-flight use ends.
std::optional<Publication> publish(TileRequests& queue, const TileCompletion& completion,
                                   TileCache& cache, std::uint64_t id, Result result,
                                   std::uint64_t staging, std::uint64_t gpu);
}
