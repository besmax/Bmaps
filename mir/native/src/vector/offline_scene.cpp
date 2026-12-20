/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "offline_scene.hpp"

#include "offline_tile.hpp"

#include <fstream>
#include <map>
#include <string_view>

namespace mir::mvt {
namespace {
Result readLocal(const std::filesystem::path& path, TileDecodeLimits limits) {
    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file) return {TileStatus::unknown, {}};
    const std::streamoff size = file.tellg();
    if (size < 0) return {TileStatus::corrupt, {}};
    if (std::uint64_t(size) > std::min(limits.maxEncodedBytes, limits.maxDecodePeakBytes))
        return {TileStatus::tooLarge, {}};
    std::vector<std::uint8_t> bytes(static_cast<std::size_t>(size));
    if (!file.seekg(0) || (size && !file.read(reinterpret_cast<char*>(bytes.data()), size)) ||
        file.peek() != std::char_traits<char>::eof()) return {TileStatus::corrupt, {}};
    return decodeOffline(bytes, limits);
}

}

void appendNames(const Layer& layer, std::vector<PointName>& names) {
    for (const auto& feature : layer.features) {
        if (names.size() == 64) break;
        if (feature.kind != Kind::point || feature.points.empty()) continue;
        const auto anchor = feature.points.front();
        if (anchor.x < 0 || anchor.y < 0 || std::uint32_t(anchor.x) >= layer.extent ||
            std::uint32_t(anchor.y) >= layer.extent) continue;
        for (std::size_t i = 0; i + 1 < feature.tags.size(); i += 2) {
            const auto key = feature.tags[i], value = feature.tags[i + 1];
            if (key >= layer.keys.size() || value >= layer.values.size() || layer.keys[key] != "name") continue;
            const auto text = std::get_if<std::string>(&layer.values[value]);
            if (text && !text->empty() && text->size() <= 255) {
                auto unit = [&](int v) { return std::uint32_t((std::uint64_t(v) << 32) / layer.extent); };
                names.push_back({unit(anchor.x), unit(anchor.y), *text});
            }
            break;
        }
    }
}

namespace {
template<class Read>
OfflineScene buildScene(Read read, std::span<const StyleRule> rules,
                             double zoom, double pixelsPerTile, OfflineLimits limits) {
    if (!(pixelsPerTile > 0) || !std::isfinite(pixelsPerTile)) return {TileStatus::corrupt, {}, {}};
    if (rules.empty()) return {TileStatus::unknown, {}, {}};
    const auto validated = evaluate({}, rules, zoom, 0, 1, limits.work);
    if (validated.error == StyleError::limit) return {TileStatus::tooLarge, {}, {}};
    if (validated.error != StyleError::none) return {TileStatus::unsupported, {}, {}};
    for (const auto& rule : rules) limits.work -= rule.widthStops.size() + 1;
    const auto tile = read(limits.tile);
    if (tile.status != TileStatus::ok) return {tile.status, {}, {}};
    std::map<std::string_view, const Layer*> layers;
    for (const auto& layer : tile.layers) layers.emplace(layer.name, &layer);
    SymbolId next = 1;
    OfflineScene scene;
    for (const auto& layer : tile.layers) appendNames(layer, scene.names);
    for (std::size_t i = 0; i < rules.size(); ++i) {
        const auto& rule = rules[i];
        const auto found = layers.find(rule.sourceLayer);
        if (found == layers.end()) continue;
        const auto& layer = *found->second;
        const auto allowance = limits.work;
        if (rule.widthStops.size() >= limits.work) return {TileStatus::tooLarge, {}, {}};
        limits.work -= rule.widthStops.size() + 1;
        for (const auto& feature : layer.features) {
            if (feature.tags.size() >= limits.work) return {TileStatus::tooLarge, {}, {}};
            limits.work -= feature.tags.size() + 1;
        }
        auto styled = evaluate(layer, rules.subspan(i, 1), zoom, limits.draws, next, allowance);
        if (styled.error != StyleError::none) return {TileStatus::tooLarge, {}, {}};
        if (styled.draws.empty()) continue;
        limits.draws -= styled.draws.size();
        next += styled.draws.size();
        std::vector<Draw> order;
        for (const auto& entry : styled.draws) order.push_back(entry.draw);
        std::vector<SymbolId> skipped;
        auto batches = tessellateBatches(order, layer.extent, pixelsPerTile, limits.mesh, {}, &skipped);
        if (!batches) return {TileStatus::tooLarge, {}, {}};
        for (const auto& entry : order) limits.mesh.points -= entry.feature->points.size();
        scene.skipped.insert(scene.skipped.end(), skipped.begin(), skipped.end());
        for (auto& mesh : *batches) {
            limits.mesh.triangles -= mesh.triangles().size();
            limits.mesh.edgeTests = mesh.remainingEdges();
            scene.batches.push_back({std::move(mesh), styled.draws.front().color, i});
        }
    }
    return scene;
}
}

OfflineScene openOfflineTile(const std::filesystem::path& path, std::span<const StyleRule> rules,
                             double zoom, double pixelsPerTile, OfflineLimits limits) {
    return buildScene([&](auto budget) { return readLocal(path, budget); }, rules, zoom, pixelsPerTile, limits);
}

OfflineScene decodeScene(std::span<const std::uint8_t> bytes, std::span<const StyleRule> rules,
                         double zoom, double pixelsPerTile, OfflineLimits limits) {
    return buildScene([&](auto budget) { return decodeOffline(bytes, budget); }, rules, zoom, pixelsPerTile, limits);
}
}
