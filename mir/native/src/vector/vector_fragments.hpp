/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/placed_symbol.hpp>
#include <mir/raster/tile_fallback.hpp>

#include <array>

namespace mir::mvt {

/// Local clip in source pixels before the common camera rotation.
std::optional<SymbolBox> sourceClip(const TileFragment& fragment, double sourcePixels);

/// Project canonical world edges relative to one shared level and origin.
/// Corners are top left, top right, bottom right and bottom left.
std::optional<std::array<LocalPoint, 4>> projectFragment(
    const TileFragment& fragment, int cameraLevel, PlaneTransform view, double degrees);

/// One half-open owner for a point anchor on a fragment boundary.
bool ownsAnchor(const TileFragment& fragment, std::int64_t x52, std::int64_t y52);
}
