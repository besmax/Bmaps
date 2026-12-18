/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "hybrid_frame.hpp"
#include "offline_scene.hpp"

#include <numbers>

namespace mir::mvt {
namespace {
LocalPoint point(const mir_raster_quad& q, int index) {
    return {q.xy[2 * index], q.xy[2 * index + 1]};
}
}

LocalPoint FragmentProjection::project(LocalPoint p) const {
    const double u = (p.x - source.left) / (source.right - source.left);
    const double v = (p.y - source.top) / (source.bottom - source.top);
    const auto component = [&](double LocalPoint::*field) {
        const double a = std::lerp(corners[0].*field, corners[1].*field, u);
        const double b = std::lerp(corners[3].*field, corners[2].*field, u);
        return std::lerp(a, b, v);
    };
    return {component(&LocalPoint::x), component(&LocalPoint::y)};
}

bool HybridFrame::image(mir_raster_quad quad, std::optional<SymbolId> id) {
    if (quad.slot >= 64) return false;
    for (auto v : quad.xy) if (!std::isfinite(v * 2)) return false;
    for (auto v : quad.uv) if (!(v >= 0 && v <= 1)) return false;
    if (!quad.opacity) return true;
    if (quads_.size() == limit_) return false;
    quads_.push_back(quad);
    ids_.push_back(id);
    return true;
}

bool HybridFrame::geometry(const PolygonMesh& mesh, std::uint32_t colorSlot, TilePose pose, double opacity, SymbolId idOffset) {
    if (colorSlot >= 64 || !(opacity >= 0 && opacity <= 1) || !(pose.scale > 0) ||
        !std::isfinite(pose.scale) || !std::isfinite(pose.clockwiseDegrees) ||
        !std::isfinite(pose.origin.x) || !std::isfinite(pose.origin.y)) return false;
    if (pose.fragment && !pose.fragment->source.valid()) return false;
    if (opacity == 0) return true;
    const auto start = quads_.size();
    const auto angle = std::remainder(pose.clockwiseDegrees, 360.) * std::numbers::pi / 180;
    const double c = std::cos(angle) * pose.scale, s = std::sin(angle) * pose.scale;
    for (const auto& t : mesh.triangles()) {
        const auto alpha = static_cast<std::uint8_t>(std::lround(255 * t.alpha * opacity));
        if (!alpha) continue;
        mir_raster_quad q{colorSlot, {}, {.5f,.5f, .5f,.5f, .5f,.5f, .5f,.5f}, alpha};
        int index = 0;
        for (auto p : {t.a, t.b, t.c, t.c}) {
            const auto mapped = pose.fragment ? pose.fragment->project(p) :
                LocalPoint{pose.origin.x + p.x*c - p.y*s, pose.origin.y + p.x*s + p.y*c};
            q.xy[index++] = static_cast<float>(mapped.x);
            q.xy[index++] = static_cast<float>(mapped.y);
        }
        if (t.id > UINT64_MAX - idOffset || !image(q, t.id + idOffset)) {
            quads_.resize(start);
            ids_.resize(start);
            return false;
        }
    }
    return true;
}

bool HybridFrame::layer(const OfflineScene& scene, std::span<const PaintSlot> palette, TilePose pose,
                        double opacity, SymbolId idOffset) {
    if (scene.status != TileStatus::ok || palette.size() > 64) return false;
    const auto start = quads_.size();
    for (const auto& batch : scene.batches) {
        const auto paint = std::find_if(palette.begin(), palette.end(), [&](const PaintSlot& entry) {
            return entry.color == batch.color;
        });
        if (paint == palette.end() || !geometry(batch.mesh, paint->slot, pose, opacity, idOffset)) {
            quads_.resize(start);
            ids_.resize(start);
            return false;
        }
    }
    return true;
}

std::optional<SymbolId> HybridFrame::pick(LocalPoint screen) const {
    for (auto i = quads_.size(); i > 0; --i) {
        if (!ids_[i - 1]) continue;
        const auto& q = quads_[i - 1];
        const auto a = point(q, 0), b = point(q, 1), c = point(q, 2), d = point(q, 3);
        if (PolygonMesh::contains(a, b, c, screen) || PolygonMesh::contains(a, c, d, screen) ||
            PolygonMesh::contains(a, c, b, screen) || PolygonMesh::contains(a, d, c, screen))
            return ids_[i - 1];
    }
    return {};
}
}
