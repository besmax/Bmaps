/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/polygon.hpp>
#include <mir/graphics/bgfx/bgfx_raster.h>

namespace mir::mvt {

struct TilePose {
    LocalPoint origin{};
    double scale{1}, clockwiseDegrees{};
};

/// One submission in painter order. Keep it with the confirmed frame for picking.
/// Background images pass through touches. Interactive images use their visible quad.
class HybridFrame {
public:
    explicit HybridFrame(std::size_t limit) : limit_(limit) {}
    bool image(mir_raster_quad quad, std::optional<SymbolId> id = {});
    bool geometry(const PolygonMesh& mesh, std::uint32_t colorSlot, TilePose pose, double opacity);
    std::span<const mir_raster_quad> quads() const { return quads_; }
    std::optional<SymbolId> pick(LocalPoint screen) const;

private:
    std::size_t limit_;
    std::vector<mir_raster_quad> quads_;
    std::vector<std::optional<SymbolId>> ids_;
};
}
