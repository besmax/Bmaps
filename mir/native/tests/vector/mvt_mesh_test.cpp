/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/mvt_mesh.hpp"

#include <cassert>
#include <cmath>

using namespace mir;
using namespace mir::mvt;

int main() {
    Feature park;
    park.kind = Kind::polygon;
    park.starts = {0, 4};
    park.points = {{-2, -2}, {12, -2}, {12, 12}, {-2, 12}, {2, 2}, {2, 4}, {4, 4}, {4, 2}};
    Feature road;
    road.kind = Kind::line;
    road.starts = {0};
    road.points = {{-5, 5}, {5, 5}, {5, 15}};
    const Draw order[]{{&park, 12, 1, 0}, {&road, 3, 0, 2}};
    const auto mesh = tessellate(order, 10, 10);
    assert(mesh && !mesh->triangles().empty());
    double area = 0, stroke = 0;
    for (const auto& t : mesh->triangles()) {
        for (auto v : {t.a, t.b, t.c}) {
            assert(v.x >= 0 && v.x <= 10 && v.y >= 0 && v.y <= 10);
        }
        const auto size = ((t.b.x-t.a.x)*(t.c.y-t.a.y) - (t.b.y-t.a.y)*(t.c.x-t.a.x)) / 2;
        assert(size > 0);
        if (t.id == 12) {
            assert(stroke == 0);
            area += size;
        } else {
            assert(t.id == 3 && t.part == PolygonPart::Stroke);
            stroke += size;
        }
    }
    assert(std::abs(area - 96) < 1e-8 && std::abs(stroke - 19.5) < 1e-8);
    assert(!mesh->pick({3, 3}));
    assert(mesh->pick({5.2, 4.9}) == 3);
    assert(mesh->pick({1, 1}) == 12);
    assert(!tessellate(order, 10, 10, 1));
    assert(!tessellate(order, 0, 10));
    assert(!tessellate(order, 10, NAN));
    road.points = {{2, 5}, {8, 5}};
    auto shortLine = tessellate(order, 10, 20);
    assert(shortLine && shortLine->pick({4.1, 9.5}) == 3 && shortLine->pick({3, 10}) == 12);
    std::vector<Draw> dense;
    for (unsigned i = 1; i <= 1600; ++i) dense.push_back({&road, i, 0, 2});
    const auto batches = tessellateBatches(dense, 10, 20, {4096, 1000000, 20000});
    assert(batches && batches->size() == 4);
    assert(batches->front().triangles().front().id == 1);
    assert(batches->back().triangles().back().id == 1600);
    assert(!tessellateBatches(dense, 10, 20, {3199, 1000000, 20000}));
    assert(!tessellateBatches(dense, 10, 20, {4096, 1000000, 1500}));
    dense.back().id = 1;
    assert(!tessellateBatches(dense, 10, 20, {4096, 1000000, 20000}));
    Feature longRoad = road;
    longRoad.points.resize(513);
    Feature touching = park;
    touching.points[4] = {-2, -2};
    const Draw mixed[]{{&longRoad, 1, 0, 1}, {&road, 2, 0, 1}, {&touching, 3, 1, 0}};
    std::vector<SymbolId> skipped;
    const auto visible = tessellateBatches(mixed, 10, 10, {4096, 1000000, 20000}, {}, &skipped);
    assert(visible && visible->size() == 1 && visible->front().triangles().front().id == 2);
    assert((skipped == std::vector<SymbolId>{1, 3}));
    const Feature missing;
    const Draw empty[]{{&missing, 4, 1, 0}};
    const auto isolated = tessellateBatches(empty, 10, 10, {100, 10, 10}, {}, &skipped);
    assert(isolated && isolated->empty());
    assert(skipped.size() == 1 && skipped.front() == 4);
    assert(!tessellateBatches({}, 10, 10, {100, 10, 10}, SymbolBox{}, &skipped));
    road.starts = {0, 7};
    assert(!tessellate(order, 10, 10));
}
