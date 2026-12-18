/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/polygon.hpp>

#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <limits>
#include <vector>

namespace {
using namespace mir;
using Ring = std::vector<LocalPoint>;
constexpr SymbolBox viewport{0, 0, 10, 10};

Ring rectangle(double l, double t, double r, double b) {
    return {{l,t}, {r,t}, {r,b}, {l,b}};
}

auto meshFor(const Polygon& polygon, SymbolBox box = viewport) {
    return PolygonMesh::make(std::span(&polygon, 1), box);
}

double cross(LocalPoint a, LocalPoint b, LocalPoint c) {
    return (b.x-a.x)*(c.y-a.y) - (b.y-a.y)*(c.x-a.x);
}

double area(const PolygonMesh& mesh, PolygonPart part, SymbolBox box = viewport) {
    double sum = 0;
    for (const auto& t : mesh.triangles()) {
        for (auto v : {t.a, t.b, t.c}) {
            assert(v.x >= box.left && v.x <= box.right && v.y >= box.top && v.y <= box.bottom);
        }
        const double twice = cross(t.a, t.b, t.c);
        assert(twice > 0);
        if (t.part == part) sum += twice / 2;
    }
    return sum;
}

bool inside(const Polygon& polygon, LocalPoint p) {
    bool odd = false;
    for (const auto& ring : polygon.rings) {
        auto a = ring.back();
        for (auto b : ring) {
            if ((a.y > p.y) != (b.y > p.y) &&
                    p.x < a.x + (b.x-a.x)*(p.y-a.y)/(b.y-a.y)) odd = !odd;
            a = b;
        }
    }
    return odd;
}

void checkFill(const Polygon& shape, double expectedArea) {
    const auto mesh = meshFor(shape).value();
    assert(std::abs(area(mesh, PolygonPart::Fill) - expectedArea) < 1e-9);
    for (int y = -5; y < 55; ++y) {
        for (int x = -5; x < 55; ++x) {
            LocalPoint p{(x+.173)/5, (y+.371)/5};
            const bool visible = x >= 0 && x < 50 && y >= 0 && y < 50 && inside(shape, p);
            int hits = 0;
            for (const auto& t : mesh.triangles()) {
                assert(t.id == shape.id && t.alpha == shape.fillAlpha && t.part == PolygonPart::Fill);
                if (cross(t.a,t.b,p) > 0 && cross(t.b,t.c,p) > 0 && cross(t.c,t.a,p) > 0) ++hits;
            }
            assert(hits == int(visible));
            assert(mesh.pick(p) == (visible ? std::optional(shape.id) : std::nullopt));
        }
    }
}

void concaveAndClipped() {
    Polygon split{17, {{{1,9}, {1,-4}, {9,-4}, {9,9}, {7,9}, {7,-1}, {3,-1}, {3,9}}}, .5};
    checkFill(split, 36);
    std::reverse(split.rings.front().begin(), split.rings.front().end());
    split.rings.front().push_back(split.rings.front().front());
    checkFill(split, 36);
    checkFill({5, {{{1,1}, {9,1}, {9,9}, {5,4}, {1,9}}}}, 44);
    checkFill({6, {{{-2,5}, {5,-2}, {12,5}, {5,12}}}}, 82);
    checkFill({7, {{{0,0}, {3,0}, {10,0}, {10,10}, {0,10}}}}, 100);
    assert(meshFor({8, {rectangle(10,0,20,10)}})->triangles().empty());
}

void holesAndEdges() {
    Polygon layers{8, {rectangle(2,2,8,8), rectangle(-1,-1,11,11), rectangle(4,4,6,6)}};
    checkFill(layers, 68);
    const auto mesh = meshFor(layers).value();
    assert(mesh.pick({0,0}) == 8 && mesh.pick({5,5}) == 8);
    assert(!mesh.pick({2,2}) && mesh.pick({8,2}) == 8);
    assert(!mesh.pick({10,1}) && !mesh.pick({1,10}) && !mesh.pick({NAN,0}));
    checkFill({9, {rectangle(-5,-5,15,15), rectangle(-1,4,11,6)}}, 80);
}

void strokeCoverage() {
    Polygon square{2, {rectangle(2,2,8,8)}, 0, 2, .4};
    const auto mesh = meshFor(square).value();
    // Four outer bevels cut half a square each. The inner square stays clear.
    assert(area(mesh, PolygonPart::Stroke) == 64 - 2 - 16);
    for (const auto& t : mesh.triangles()) assert(t.part == PolygonPart::Stroke && t.alpha == .4);
    assert(!mesh.pick({5,5}) && !mesh.pick({1.2,1.2}));
    assert(mesh.pick({1.8,1.8}) == 2 && mesh.pick({2.8,2.8}) == 2);
    square.strokeWidth = 8;
    assert(meshFor(square)->pick({5,5}) == 2);
    square.strokeWidth = 2;
    square.rings = {rectangle(-2,-2,12,12), rectangle(2,2,8,8)};
    assert(area(meshFor(square).value(), PolygonPart::Stroke) == 46);
    square.rings = {rectangle(-2,-2,6,12)};
    const auto clipped = meshFor(square).value();
    assert(area(clipped, PolygonPart::Stroke) == 20);
    assert(!clipped.pick({.1,5}) && !clipped.pick({3,.1}) && clipped.pick({6.5,0}) == 2);
    square.rings = {rectangle(-3,-2,-.5,12)};
    assert(area(meshFor(square).value(), PolygonPart::Stroke) == 5);
}

void painterOrder() {
    const std::array scene{
        Polygon{9, {rectangle(1,1,7,7)}, .6, 2, .3},
        Polygon{3, {rectangle(4,4,9,9)}, .25, 1, .8},
        Polygon{1, {rectangle(0,0,10,10)}, 0, 3, 0}
    };
    const auto mesh = PolygonMesh::make(scene, viewport).value();
    const double alphas[]{.6,.3,.25,.8};
    int previous = -1;
    for (const auto& t : mesh.triangles()) {
        assert(t.id == 9 || t.id == 3);
        const int index = (t.id == 9 ? 0 : 2) + (t.part == PolygonPart::Stroke);
        assert(t.alpha == alphas[index] && (index == previous || index == previous + 1));
        previous = index;
    }
    assert(previous == 3);
    assert(mesh.pick({7,6}) == 3 && mesh.pick({3.75,5}) == 3 && mesh.pick({2,2}) == 9);
    assert(!mesh.pick({9.9,9.9}));
}

void roundedBevelKeepsStrokeCoverage() {
    // Collinear centerline edges of different lengths round their scaled normals differently.
    const Polygon stroke{2, {{{9695424,9779264}, {10000000,10000000}, {10628188,10455268},
                              {11752534.424591688,7581817.5335947098}}}, 0, 5972933.4000000004};
    const LocalPoint probe{9544341.0496061612,10628727.441265374};
    const auto mesh = meshFor(stroke, {probe.x-1, probe.y-1, probe.x+1, probe.y+1});
    assert(mesh && mesh->pick(probe) == stroke.id);
}

void invalidInputs() {
    const Polygon good{1, {rectangle(1,1,9,9)}};
    assert(!meshFor(good, {}) && !meshFor(good, {0,0,INFINITY,10}));
    assert(!meshFor({2, {}}));
    for (const Ring& bad : std::vector<Ring>{
            {}, {{0,0},{1,1}}, {{1,1},{2,2},{3,3}}, {{1,1},{NAN,2},{2,1}},
            {{0,0},{1,1},{1,1},{0,2}}, {{0,0},{3,0},{2,0},{1,2}},
            {{0,0},{9,9},{0,8},{7,0}}, {{0,0},{0,1},{std::numeric_limits<double>::max(),2}}}) {
        assert(!meshFor({1, {bad}}));
    }
    assert(!meshFor({2, {good.rings[0], rectangle(3,3,10,10)}}));
    assert(!meshFor({2, {good.rings[0], rectangle(1,3,5,7)}}));
    for (double invalid : {-1., 1.1, double(NAN), double(INFINITY)}) {
        assert(!meshFor({2, good.rings, invalid}));
        assert(!meshFor({2, good.rings, .3, 1, invalid}));
    }
    for (double width : {-1., double(NAN), double(INFINITY)})
        assert(!meshFor({2, good.rings, .3, width}));
    assert(!PolygonMesh::make(std::array{good, good}, viewport));
    assert(!PolygonMesh::make(std::array{good, Polygon{2, {}}}, viewport));
    assert(PolygonMesh::make({}, viewport)->triangles().empty());
    Ring excessive;
    for (int i = 0; i < 8192; ++i) excessive.push_back({i/1000., 1});
    excessive.push_back({1,2});
    assert(!meshFor({2, {excessive}}));
}
}

void rasterVisibility() {
    const Polygon layers[]{
        {1, {rectangle(0,0,10,10)}},
        {2, {rectangle(1,1,9,9)}, .49 / 255, 1, .49 / 255},
        {3, {rectangle(5,2,5.00000001,7)}},
        {4, {rectangle(6,2,8,7)}, .5 / 255},
    };
    const auto mesh = PolygonMesh::make(layers, viewport).value().forRaster();
    assert(mesh.pick({5.000000005,4}) == 1);
    assert(mesh.pick({1,3}) == 1);
    assert(mesh.pick({7,4}) == 4);
}

int main() {
    rasterVisibility();
    const Polygon simple{9, {rectangle(0,0,9,9)}, 1, 1, 1};
    assert(!PolygonMesh::make(std::span(&simple, 1), viewport, 1));
    assert(PolygonMesh::make(std::span(&simple, 1), viewport, 100000));
    concaveAndClipped();
    holesAndEdges();
    strokeCoverage();
    roundedBevelKeepsStrokeCoverage();
    painterOrder();
    invalidInputs();
}
