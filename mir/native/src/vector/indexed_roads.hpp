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
inline bool clip(std::vector<LocalPoint>& polygon, MeshLimits& budget) {
    if (std::all_of(polygon.begin(), polygon.end(), [](LocalPoint p) {
        return p.x >= 0 && p.x <= 1 && p.y >= 0 && p.y <= 1;
    })) {
        if (polygon.size()*4 > budget.edgeTests) return false;
        budget.edgeTests -= polygon.size()*4;
        return true;
    }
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
    return true;
}

inline bool append(IndexedBatch& batch, std::vector<LocalPoint> polygon, reference::Pixel color,
                   MeshLimits& budget, size_t reuseA = SIZE_MAX, size_t reuseB = SIZE_MAX) {
    if (!clip(polygon, budget)) return false;
    if (polygon.size() < 3) return true;
    if (polygon.size()-2 > budget.triangles) return false;
    uint16_t first = 0, previous = 0;
    size_t count = 0;
    for (auto p : polygon) {
        const float x = float(std::clamp(p.x,0.,1.)), y = float(std::clamp(p.y,0.,1.));
        size_t index = batch.vertices.size();
        for (auto candidate : {reuseA,reuseB}) {
            if (candidate < batch.vertices.size() &&
                batch.vertices[candidate].x == x && batch.vertices[candidate].y == y) index = candidate;
        }
        if (index >= 65535) return false;
        if (index == batch.vertices.size()) batch.vertices.push_back({x,y,0,0,0,color.r,color.g,color.b,255});
        if (!count) first = uint16_t(index);
        if (count >= 2) {
            const auto& a = batch.vertices[first];
            const auto& b = batch.vertices[previous];
            if ((b.x-a.x)*(y-a.y) > (b.y-a.y)*(x-a.x)) {
                batch.indices.insert(batch.indices.end(), {first,previous,uint16_t(index)});
                --budget.triangles;
            }
        }
        previous = uint16_t(index);
        ++count;
    }
    return true;
}

struct Ray {
    LocalPoint origin, normal;
    double angle;
    size_t positive, negative;
};

// The nearest point on a polyline is either on a segment body or at a
// junction. Only directions facing away from every incident segment need
// a disk sector. Its arc has the same maximum angular step as the full disk.
inline bool joins(IndexedBatch& batch, std::vector<Ray>& rays, double radius,
                  const RoadPaint& paint, MeshLimits& budget) {
    std::sort(rays.begin(), rays.end(), [](const Ray& a, const Ray& b) {
        return std::tie(a.origin.x, a.origin.y, a.angle) < std::tie(b.origin.x, b.origin.y, b.angle);
    });
    constexpr double pi = std::numbers::pi;
    const int sides = 4 * int(std::ceil(std::clamp(std::sqrt(paint.width), 4., 16.)));
    for (size_t first = 0; first < rays.size();) {
        auto p = rays[first].origin;
        size_t end = first+1;
        while (end < rays.size() && rays[end].origin == p) ++end;
        for (size_t i = first; i < end; ++i) {
            const auto& a = rays[i];
            const auto& b = rays[i+1 == end ? first : i+1];
            double sweep = b.angle-a.angle + (i+1 == end ? pi : -pi);
            if (sweep <= 0) continue;
            const int count = int(std::ceil(sweep*sides/(2*pi)));
            std::vector<LocalPoint> polygon;
            polygon.reserve(count+2);
            if (end-first != 1) polygon.push_back(p);
            polygon.push_back({p.x+a.normal.x, p.y+a.normal.y});
            for (int j = 1; j < count; ++j) {
                double angle = a.angle+pi/2+sweep*j/count;
                polygon.push_back({p.x+radius*std::cos(angle), p.y+radius*std::sin(angle)});
            }
            polygon.push_back({p.x-b.normal.x, p.y-b.normal.y});
            if (!append(batch, std::move(polygon), paint.rgba, budget, a.positive, b.negative)) return false;
        }
        first = end;
    }
    return true;
}

inline bool path(IndexedBatch& batch, std::vector<Ray>& rays, std::span<const Point> points,
                 double extent, double radius, const RoadPaint& paint, MeshLimits& limits) {
    bool segment = false;
    for (size_t i = 1; i < points.size(); ++i) {
        auto a = LocalPoint{points[i-1].x/extent, points[i-1].y/extent};
        auto b = LocalPoint{points[i].x/extent, points[i].y/extent};
        if (a == b) continue;
        segment = true;
        if (std::max(a.x,b.x) < -radius || std::min(a.x,b.x) > 1+radius ||
            std::max(a.y,b.y) < -radius || std::min(a.y,b.y) > 1+radius) continue;
        double dx = b.x-a.x, dy = b.y-a.y;
        double length = std::hypot(dx,dy);
        double nx = -dy/length*radius, ny = dx/length*radius;
        const auto base = batch.vertices.size();
        if (!append(batch, {{a.x+nx,a.y+ny},{a.x-nx,a.y-ny},
                            {b.x-nx,b.y-ny},{b.x+nx,b.y+ny}}, paint.rgba, limits)) return false;
        const bool quad = batch.vertices.size() == base+4;
        rays.push_back({a, {nx,ny}, std::atan2(dy,dx), quad ? base : SIZE_MAX, quad ? base+1 : SIZE_MAX});
        rays.push_back({b, {-nx,-ny}, std::atan2(-dy,-dx), quad ? base+2 : SIZE_MAX, quad ? base+3 : SIZE_MAX});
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
            feature->starts.size() > feature->points.size()/2 ||
            paint.rgba.a != 255 || !(paint.width > 0 && paint.width <= 512)) return {};
        limits.points -= feature->points.size();
        const double radius = paint.width / (2*scale);
        std::vector<roads::Ray> rays;
        rays.reserve(2*(feature->points.size()-feature->starts.size()));
        for (size_t i = 0; i < feature->starts.size(); ++i) {
            auto begin = feature->starts[i];
            auto end = i+1 == feature->starts.size() ? feature->points.size() : feature->starts[i+1];
            if (end <= begin || end > feature->points.size() ||
                !roads::path(batch, rays, std::span(feature->points).subspan(begin, end-begin),
                             extent, radius, paint, limits)) return {};
        }
        if (!roads::joins(batch, rays, radius, paint, limits)) return {};
    }
    return batch;
}
}
