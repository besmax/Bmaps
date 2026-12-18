/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "mvt_pipeline.hpp"

namespace mir::mvt {

void appendDemand(std::vector<TileDemand>& demands, const std::string& layer, const TilePlan& plan) {
    std::map<TileKey, std::size_t> seen;
    for (std::size_t i = 0; i < demands.size(); ++i) seen.emplace(demands[i].key, i);
    auto append = [&](const PlannedTile& tile, int level, TilePriority priority) {
        TileKey key{layer, level, tile.canonical.x, tile.canonical.y};
        auto [entry, added] = seen.emplace(key, demands.size());
        if (added) demands.push_back({std::move(key), priority});
        else {
            auto& current = demands[entry->second].priority;
            current = std::min(current, priority);
        }
    };
    for (const auto& tile : plan.tiles) append(tile, plan.level, TilePriority::Uncovered);
    for (const auto& fallback : plan.fallbacks) append(fallback.tile, fallback.level, TilePriority::Detail);
}

std::optional<LocalPoint> project(const PlaneTransform& view, const PlannedTile& tile,
                                  Point point, std::uint32_t extent) {
    if (!extent) return {};
    PlaneTransform source{{{tile.raw.x, 0}, {tile.raw.y, 0}}, double(extent)};
    const auto world = source.unproject({double(point.x), double(point.y)});
    return world ? view.project(*world) : std::nullopt;
}

std::optional<Publication> publish(TileRequests& queue, const TileCompletion& completion,
                                   TileCache& cache, std::uint64_t id, Result result,
                                   std::uint64_t staging, std::uint64_t gpu) {
    if (!queue.accept(completion) || result.status != TileStatus::ok) return {};
    auto key = completion.key();
    // An empty tile still carries source identity and suppresses repeated reads.
    const std::uint64_t metadata = sizeof(Publication) + key.layer.size();
    if (result.chargedBytes > UINT64_MAX - metadata) return {};
    auto releases = cache.admit(id, {0, metadata + result.chargedBytes, staging, gpu});
    if (!releases) return {};
    if (!cache.pin(id)) throw std::logic_error("Newly admitted vector tile unavailable");
    return Publication{std::move(key), std::move(result.layers), std::move(*releases)};
}
}
