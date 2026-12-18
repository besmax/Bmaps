/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt_mesh.hpp"
#include "../graphics/reference_vertex.hpp"
#include <map>
#include <tuple>

namespace mir::mvt {

struct Paint {
    const Feature* feature;
    reference::Pixel rgba;
};

struct IndexedBatch {
    std::vector<reference::Vertex> vertices;
    std::vector<std::uint16_t> indices;
    std::size_t bytes() const {
        return vertices.size() * sizeof(reference::Vertex) + indices.size() * sizeof(std::uint16_t);
    }
};

inline std::optional<IndexedBatch> indexedFills(std::span<const Paint> paints, std::uint32_t extent,
                                                MeshLimits limits) {
    if (paints.size() > limits.points / 3) return {};
    std::vector<Draw> order;
    for (const auto& paint : paints) {
        if (!paint.feature || paint.feature->kind != Kind::polygon) return {};
        order.push_back({paint.feature, order.size()+1, 1, 0, 1, true});
    }
    limits.triangles = std::min<std::size_t>(limits.triangles, 65535);
    auto meshes = tessellateBatches(order, extent, 1, limits);
    if (!meshes) return {};
    IndexedBatch batch;
    std::map<std::tuple<SymbolId,float,float>, std::uint16_t> indices;
    for (const auto& mesh : *meshes) {
        for (const auto& triangle : mesh.triangles()) {
            const auto color = paints[triangle.id-1].rgba;
            auto premultiply = [&](int value) { return uint8_t((value * color.a + 127) / 255); };
            for (auto point : {triangle.a, triangle.b, triangle.c}) {
                auto [it, added] = indices.try_emplace({triangle.id, float(point.x), float(point.y)},
                                                        batch.vertices.size());
                if (added) {
                    if (batch.vertices.size() >= 65535) return {};
                    batch.vertices.push_back({float(point.x), float(point.y), 0, 0, 0,
                        premultiply(color.r), premultiply(color.g), premultiply(color.b), color.a});
                }
                batch.indices.push_back(it->second);
            }
        }
    }
    return batch;
}

} // namespace mir::mvt
