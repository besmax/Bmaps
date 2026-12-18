/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt_style.hpp"

#include <filesystem>

namespace mir::mvt {

struct OfflineLimits {
    TileDecodeLimits tile{};
    MeshLimits mesh{65536, 1u << 22, 131072};
    std::size_t draws{8192}, work{1u << 20};
};

struct PaintedMesh {
    PolygonMesh mesh;
    std::uint32_t color;
    std::size_t rule;
};

struct PointName {
    std::uint32_t x, y;
    std::string text;
    float dx{}, dy{};
};

void appendNames(const Layer& layer, std::vector<PointName>& names);

struct OfflineScene {
    TileStatus status{};
    std::vector<PaintedMesh> batches;
    std::vector<SymbolId> skipped;
    std::vector<PointName> names{};
};

OfflineScene decodeScene(std::span<const std::uint8_t> bytes, std::span<const StyleRule> rules,
                         double zoom, double pixelsPerTile, OfflineLimits limits = {});

/// The host supplies a validated local asset path and ordered packaged rules.
/// Output owns its triangles and survives source closure. No network fallback.
OfflineScene openOfflineTile(const std::filesystem::path& path, std::span<const StyleRule> rules,
                             double zoom, double pixelsPerTile, OfflineLimits limits = {});
}
