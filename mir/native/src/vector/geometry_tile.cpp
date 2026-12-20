/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "geometry_tile.hpp"
#include "offline_tile.hpp"

namespace mir::mvt {

TileDecodeLimits geometryLimits() {
    TileDecodeLimits limits;
    limits.maxEncodedBytes = 2u << 20;
    limits.maxDecodePeakBytes = 28u << 20;
    limits.maxDecodedBytes = 20u << 20;
    return limits;
}

GeometryDecode decodeGeometry(std::span<const std::uint8_t> bytes, TileDecodeLimits limits) {
    if (limits.maxDecodedBytes < sizeof(GeometryTile) || limits.maxDecodePeakBytes < sizeof(GeometryTile))
        return {TileStatus::tooLarge, nullptr};
    limits.maxDecodedBytes -= sizeof(GeometryTile);
    limits.maxDecodePeakBytes -= sizeof(GeometryTile);
    auto result = decodeOffline(bytes, limits);
    if (result.status != TileStatus::ok) return {result.status, nullptr};
    std::unique_ptr<const GeometryTile> tile(new (std::nothrow) GeometryTile(std::move(result)));
    if (!tile) return {TileStatus::tooLarge, nullptr};
    return {TileStatus::ok, std::move(tile)};
}

const Feature* GeometryTile::feature(FeatureIndex index) const {
    if (index.layer >= layers_.size()) return nullptr;
    const auto& features = layers_[index.layer].features;
    return index.ordinal < features.size() ? &features[index.ordinal] : nullptr;
}

const Value* GeometryTile::property(FeatureIndex index, std::string_view key) const {
    const auto* item = feature(index);
    if (!item) return nullptr;
    const auto& layer = layers_[index.layer];
    for (std::size_t i = 0; i < item->tags.size(); i += 2) {
        if (layer.keys[item->tags[i]] == key) return &layer.values[item->tags[i+1]];
    }
    return nullptr;
}

}
