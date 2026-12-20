/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt.hpp"

#include <memory>
#include <string_view>

namespace mir::mvt {

/// Local to one decoded tile. Source feature IDs can repeat or be absent.
struct FeatureIndex {
    std::size_t layer, ordinal;
    bool operator==(const FeatureIndex&) const = default;
};

struct GeometryDecode;

TileDecodeLimits geometryLimits();
GeometryDecode decodeGeometry(std::span<const std::uint8_t> bytes, TileDecodeLimits limits = geometryLimits());

/// Owns the decoder's original coordinates, path boundaries and property tables.
/// All views and pointers expire with the tile. The cache owns the source key and revision.
class GeometryTile final {
public:
    GeometryTile(const GeometryTile&) = delete;
    GeometryTile& operator=(const GeometryTile&) = delete;

    std::span<const Layer> layers() const { return layers_; }
    std::size_t chargedBytes() const { return charged_; }
    const Feature* feature(FeatureIndex index) const;
    const Value* property(FeatureIndex index, std::string_view key) const;

private:
    friend GeometryDecode decodeGeometry(std::span<const std::uint8_t>, TileDecodeLimits);
    explicit GeometryTile(Result&& result)
        : layers_(std::move(result.layers)), charged_(sizeof(GeometryTile) + result.chargedBytes) {}

    std::vector<Layer> layers_;
    std::size_t charged_;
};

/// Build Stage 7.1 fallback contours from retained data without reading the source again.
/// Buffers and return values follow mir_vector_paths. Keys are NUL-terminated layer names.
int writeGeometryPaths(const GeometryTile& tile, std::string_view keys, std::span<float> output,
                       std::span<std::uint8_t> labels);

struct GeometryDecode {
    TileStatus status;
    std::unique_ptr<const GeometryTile> tile;
};

}
