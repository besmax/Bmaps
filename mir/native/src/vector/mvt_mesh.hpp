/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt.hpp"
#include <mir/geometry/polygon.hpp>

namespace mir::mvt {

struct Draw {
    const Feature* feature;
    SymbolId id;
    double fillAlpha, strokePixels, strokeAlpha{1};
    bool nonzeroFill{};
};

/// One ordered batch in tile-local physical pixels. Clip buffered geometry
/// after stroke expansion. The caller supplies unique frame-local picking IDs.
std::optional<PolygonMesh> tessellate(std::span<const Draw> order, std::uint32_t extent,
                                     double pixelsPerTile, std::size_t edgeBudget = 1u << 20,
                                     std::optional<SymbolBox> clip = {});

struct MeshLimits {
    std::size_t points, edgeTests, triangles;
};

/// Split at feature boundaries, carrying work limits across all batches.
/// Supply skipped to isolate unsupported shapes and collect their IDs on success.
std::optional<std::vector<PolygonMesh>> tessellateBatches(std::span<const Draw> order, std::uint32_t extent,
                                                          double pixelsPerTile, MeshLimits limits,
                                     std::optional<SymbolBox> clip = {}, std::vector<SymbolId>* skipped = nullptr);
}
