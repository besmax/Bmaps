/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "indexed_geometry.hpp"
#include <numbers>

namespace mir::mvt {

struct RoadPaint {
    const Feature* feature;
    reference::Pixel rgba;
    double width;
};

namespace roads {

/// Clip after expansion so a buffered centerline can cover the tile edge.
inline bool append(IndexedBatch& batch, std::vector<LocalPoint> polygon, reference::Pixel color,
                   MeshLimits& budget) {
    std::vector<LocalPoint> clipped;
    for (int side = 0; side < 4; ++side) {
        if (polygon.empty()) return true;
        if (polygon.size() > budget.edgeTests) return false;
        budget.edgeTests -= polygon.size();
        auto distance = [side](LocalPoint p) {
            double axis = side < 2 ? p.x : p.y;
            return side % 2 ? 1-axis : axis;
        };
        clipped.clear();
        auto a = polygon.back();
        for (auto b : polygon) {
            double da = distance(a), db = distance(b);
            if ((da < 0) != (db < 0)) {
                const double t = da/(da-db);
                clipped.push_back({std::lerp(a.x,b.x,t), std::lerp(a.y,b.y,t)});
            }
            if (db >= 0) clipped.push_back(b);
            a = b;
        }
        polygon.swap(clipped);
    }
    if (polygon.size() < 3) return true;
    const auto base = batch.vertices.size();
    if (base + polygon.size() > 65535 || polygon.size()-2 > budget.triangles) return false;
    for (auto p : polygon) {
        batch.vertices.push_back({float(std::clamp(p.x,0.,1.)), float(std::clamp(p.y,0.,1.)),
                                  0,0,0,color.r,color.g,color.b,255});
    }
    const auto& a = batch.vertices[base];
    for (size_t i = base+2; i < batch.vertices.size(); ++i) {
        const auto& b = batch.vertices[i-1];
        const auto& c = batch.vertices[i];
        if ((b.x-a.x)*(c.y-a.y) <= (b.y-a.y)*(c.x-a.x)) continue;
        batch.indices.insert(batch.indices.end(), {uint16_t(base),uint16_t(i-1),uint16_t(i)});
        --budget.triangles;
    }
    return true;
}

inline bool path(IndexedBatch& batch, std::span<const Point> points, double extent, double scale,
                 const RoadPaint& paint, MeshLimits& limits) {
    const double radius = paint.width / (2*scale);
    const int sides = 4 * int(std::ceil(std::clamp(std::sqrt(paint.width), 4., 16.)));
    std::optional<LocalPoint> previous;
    bool segment = false;
    for (auto point : points) {
        LocalPoint p{point.x/extent, point.y/extent};
        if (previous == p) continue;
        if (previous) {
            const auto a = *previous;
            double dx = p.x-a.x, dy = p.y-a.y;
            const auto length = std::hypot(dx,dy);
            double nx = -dy/length*radius, ny = dx/length*radius;
            if (!append(batch, {{a.x+nx,a.y+ny},{a.x-nx,a.y-ny},
                                {p.x-nx,p.y-ny},{p.x+nx,p.y+ny}}, paint.rgba, limits)) return false;
            segment = true;
        }
        std::vector<LocalPoint> disk;
        disk.reserve(sides);
        for (int i = 0; i < sides; ++i) {
            const double angle = 2*std::numbers::pi*i/sides;
            disk.push_back({p.x+radius*std::cos(angle),p.y+radius*std::sin(angle)});
        }
        if (!append(batch, std::move(disk), paint.rgba, limits)) return false;
        previous = p;
    }
    return segment;
}
}

/// Opaque segments and round joins may overlap. Translucent roads require the CPU fallback.
/// Include display scale and ordered stroke paints in the geometry variant.
inline std::optional<IndexedBatch> indexedRoads(std::span<const RoadPaint> paints, uint32_t extent,
                                                double scale, MeshLimits limits) {
    if (!extent || !(scale >= 1) || !std::isfinite(scale)) return {};
    limits.triangles = std::min<size_t>(limits.triangles, 65535);
    IndexedBatch batch;
    for (const auto& paint : paints) {
        const auto* feature = paint.feature;
        if (!feature || feature->kind != Kind::line || feature->starts.empty() ||
            feature->starts.front() || feature->points.size() > limits.points ||
            paint.rgba.a != 255 || !(paint.width > 0 && paint.width <= 512)) return {};
        limits.points -= feature->points.size();
        for (size_t i = 0; i < feature->starts.size(); ++i) {
            auto begin = feature->starts[i];
            auto end = i+1 == feature->starts.size() ? feature->points.size() : feature->starts[i+1];
            if (end <= begin || end > feature->points.size() ||
                !roads::path(batch, std::span(feature->points).subspan(begin, end-begin),
                             extent, scale, paint, limits)) return {};
        }
    }
    return batch;
}
}
