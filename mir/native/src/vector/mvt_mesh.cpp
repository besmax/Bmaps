/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "mvt_mesh.hpp"

namespace mir::mvt {
namespace {
std::optional<Polygon> convert(const Draw& draw, double scale) {
    const auto& feature = *draw.feature;
    Polygon shape{draw.id, {}, draw.fillAlpha, draw.strokePixels, draw.strokeAlpha, feature.kind == Kind::line, draw.nonzeroFill};
    for (std::size_t i = 0; i < feature.starts.size(); ++i) {
        const auto start = feature.starts[i];
        const auto end = i + 1 == feature.starts.size() ? feature.points.size() : feature.starts[i + 1];
        if (start >= end || end > feature.points.size()) return {};
        auto& path = shape.rings.emplace_back();
        path.reserve(end - start);
        for (auto j = start; j < end; ++j) {
            auto p = feature.points[j];
            path.push_back({scale * p.x, scale * p.y});
        }
    }
    return shape;
}
}

std::optional<PolygonMesh> tessellate(std::span<const Draw> order, std::uint32_t extent,
                                     double pixelsPerTile, std::size_t edgeBudget,
                                     std::optional<SymbolBox> clip) {
    if (!extent || !(pixelsPerTile > 0) || !std::isfinite(pixelsPerTile)) return {};
    const auto box = clip.value_or(SymbolBox{0, 0, pixelsPerTile, pixelsPerTile});
    if (!box.valid() || box.left < 0 || box.top < 0 || box.right > pixelsPerTile || box.bottom > pixelsPerTile)
        return {};
    std::size_t remaining = PolygonMesh::maxPoints;
    if (order.size() > remaining / 2) return {};
    std::vector<Polygon> polygons;
    polygons.reserve(order.size());
    const double scale = pixelsPerTile / extent;
    for (const auto& draw : order) {
        if (!draw.feature) return {};
        const auto& feature = *draw.feature;
        if ((feature.kind != Kind::polygon && feature.kind != Kind::line) ||
            feature.starts.empty() || feature.starts.front() != 0 ||
            feature.points.size() > remaining || feature.starts.size() > feature.points.size() / 2) return {};
        remaining -= feature.points.size();
        auto shape = convert(draw, scale);
        if (!shape) return {};
        polygons.push_back(std::move(*shape));
    }
    return PolygonMesh::make(polygons, box, edgeBudget);
}

std::optional<std::vector<PolygonMesh>> tessellateBatches(std::span<const Draw> order, std::uint32_t extent,
                                                          double pixelsPerTile, MeshLimits limits,
                                     std::optional<SymbolBox> clip, std::vector<SymbolId>* skipped) {
    if (!extent || !(pixelsPerTile > 0) || !std::isfinite(pixelsPerTile)) return {};
    if (clip && (!clip->valid() || clip->left < 0 || clip->top < 0 ||
                 clip->right > pixelsPerTile || clip->bottom > pixelsPerTile)) return {};
    if (skipped) {
        std::vector<SymbolId> rejected;
        std::vector<Draw> supported;
        std::set<SymbolId> checked;
        auto remaining = limits.points;
        for (const auto& draw : order) {
            if (!draw.feature || !checked.insert(draw.id).second) return {};
            const auto& f = *draw.feature;
            const auto cost = std::max<std::size_t>(1, f.points.size());
            if (cost > remaining) return {};
            remaining -= cost;
            if (f.points.size() > PolygonMesh::maxPoints || f.starts.empty() || f.starts.front() != 0 ||
                f.starts.size() > f.points.size() / 2 || (f.kind != Kind::polygon && f.kind != Kind::line)) {
                rejected.push_back(draw.id);
                continue;
            }
            const auto checks = f.kind == Kind::polygon ? cost * cost : cost;
            if (checks > limits.edgeTests) return {};
            limits.edgeTests -= checks;
            const auto shape = convert(draw, pixelsPerTile / extent);
            if (shape && PolygonMesh::supportsShape(*shape)) supported.push_back(draw);
            else rejected.push_back(draw.id);
        }
        auto batches = tessellateBatches(supported, extent, pixelsPerTile, limits, clip);
        if (batches) *skipped = std::move(rejected);
        return batches;
    }
    std::set<SymbolId> ids;
    std::vector<PolygonMesh> result;
    while (!order.empty()) {
        std::size_t room = PolygonMesh::maxPoints;
        std::size_t count = 0;
        for (const auto& draw : order) {
            if (!draw.feature) return {};
            const auto size = draw.feature->points.size();
            if (size > room) break;
            if (size < 2 || size > limits.points || !ids.insert(draw.id).second) return {};
            room -= size;
            limits.points -= size;
            ++count;
        }
        if (!count) return {};
        auto batch = tessellate(order.first(count), extent, pixelsPerTile, limits.edgeTests, clip);
        if (!batch || batch->triangles().size() > limits.triangles) return {};
        limits.edgeTests = batch->remainingEdges();
        limits.triangles -= batch->triangles().size();
        result.push_back(std::move(*batch));
        order = order.subspan(count);
    }
    return result;
}
}
