/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/polygon_sample.h>
#include <mir/graphics/bgfx/bgfx_raster.h>
#include <mir/geometry/polygon.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <numbers>
#include <vector>

namespace {
using namespace mir;

constexpr uint32_t firstSlot = 4;
constexpr std::array<uint8_t, 4> palette[]{
    {16, 185, 174, 255}, {136, 255, 230, 255},
    {255, 94, 78, 255}, {255, 211, 121, 255}
};

thread_local uint64_t loadedOwner{}, loadedGeneration{};

int loadPalette(uint64_t owner, uint64_t generation) {
    if (loadedOwner == owner && loadedGeneration == generation) return MIR_BGFX_OK;
    for (uint32_t i = 0; i < std::size(palette); ++i) {
        const auto& color = palette[i];
        const int status = mir_bgfx_raster_upload(owner, generation, firstSlot+i, 1, 1,
                                                  color.data(), color.size());
        if (status) return status;
    }
    loadedOwner = owner;
    loadedGeneration = generation;
    return MIR_BGFX_OK;
}

struct Scene {
    mir_bgfx_clip clip;
    double pan;

    LocalPoint point(double x, double y) const {
        return {clip.x + (x+pan)*clip.width/100, clip.y + y*clip.height/100};
    }

    std::optional<PolygonMesh> mesh() const {
        const double stroke = std::min(clip.width, clip.height) * .02;
        const std::array polygons{
            Polygon{1, {
                {point(-6,14), point(49,14), point(68,33), point(68,76),
                 point(52,76), point(52,88), point(-6,88)},
                {point(14,32), point(29,32), point(35,38), point(35,56),
                 point(29,62), point(14,62), point(8,56), point(8,38)}
            }, .56, stroke, .88},
            Polygon{2, {
                {point(44,43), point(74,20), point(106,38), point(106,86),
                 point(78,86), point(65,70), point(44,70)}
            }, .64, stroke, .94}
        };
        return PolygonMesh::make(polygons, {double(clip.x), double(clip.y),
            double(clip.x) + clip.width, double(clip.y) + clip.height});
    }

    // Known landmarks exercise the hole, outer stroke, overlap and concave gap
    // without deriving expected IDs from triangle order.
    bool validPicks(const PolygonMesh& mesh) const {
        auto stroke = point(22,14);
        stroke.y -= std::min(clip.width, clip.height) * .005;
        return !mesh.pick(point(22,48)) && mesh.pick(stroke) == 1 &&
            mesh.pick(point(22,24)) == 1 && mesh.pick(point(56,55)) == 2 &&
            mesh.pick(point(82,55)) == 2 && !mesh.pick(point(62,84)) &&
            !mesh.pick({clip.x - .5, clip.y + clip.height * .5});
    }
};

std::vector<mir_raster_quad> rasterQuads(const PolygonMesh& mesh) {
    std::vector<mir_raster_quad> quads;
    quads.reserve(mesh.triangles().size());
    for (const auto& t : mesh.triangles()) {
        const auto slot = firstSlot + (t.id == 2 ? 2u : 0u) + (t.part == PolygonPart::Stroke);
        // The raster backend expands ABC and ACD. Repeating C leaves only ABC.
        mir_raster_quad q{slot, {float(t.a.x), float(t.a.y), float(t.b.x), float(t.b.y),
                                float(t.c.x), float(t.c.y), float(t.c.x), float(t.c.y)},
                          {.5f,.5f, .5f,.5f, .5f,.5f, .5f,.5f}, uint8_t(std::lround(255*t.alpha))};
        quads.push_back(q);
    }
    return quads;
}
} // namespace

int mir_polygon_sample(uint64_t owner, const mir_bgfx_plan* plan) {
    if (!owner || !plan || !plan->generation || plan->camera.timestamp_nanos < 0) return MIR_BGFX_INVALID;
    const auto& c = plan->clip;
    if (c.x < 0 || c.y < 0 || c.width <= 0 || c.height <= 0 ||
        c.x > UINT16_MAX - c.width || c.y > UINT16_MAX - c.height) return MIR_BGFX_INVALID;
    try {
        constexpr int64_t period = 8'000'000'000;
        const double phase = (plan->camera.timestamp_nanos % period) * (2 * std::numbers::pi / period);
        const Scene scene{c, 10 * std::sin(phase)};
        const auto mesh = scene.mesh();
        if (!mesh) return MIR_BGFX_INVALID;
        const auto raster = mesh->forRaster();
        if (!scene.validPicks(raster)) return MIR_BGFX_INVALID;
        const auto quads = rasterQuads(raster);
        if (int status = loadPalette(owner, plan->generation)) return status;
        const int status = mir_bgfx_raster_frame(owner, plan, quads.data(), quads.size());
        if (status == MIR_BGFX_RESOURCES) loadedOwner = loadedGeneration = 0;
        return status;
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
