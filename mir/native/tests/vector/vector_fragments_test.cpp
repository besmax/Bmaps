/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/vector_fragments.hpp"
#include "vector/mvt_mesh.hpp"
#include "vector/hybrid_frame.hpp"

#include <cassert>
#include <cmath>

using namespace mir;
using namespace mir::mvt;

int main() {
    const TileKey parent{"base", 0, 0, 0}, target{"base", 1, 0, 0}, child{"base", 2, 0, 0};
    const TileRegion coverage[]{{target}, {parent}, {child}};
    const ReadyTile ready[]{{child, 8}, {parent, 8}, {target, 7}};
    const auto plan = planTileFallback({target}, 8, coverage, ready);
    assert(plan && plan->size() == 3);
    const auto childBox = sourceClip(plan->front(), 256);
    assert(childBox && childBox->left == 0 && childBox->right == 256);
    for (int i = 0; i < 180; ++i) {
        const double side = 256 * std::exp2(i / 90.);
        const PlaneTransform view{{{0, 0.1 + i * 0.001}, {0, 0.3}}, side};
        const auto first = projectFragment(plan->front(), 1, view, i);
        assert(first);
        int neighbors = 0;
        double total = 0;
        for (auto& f : *plan) {
            const auto quad = projectFragment(f, 1, view, i);
            assert(quad);
            if (f.key == parent) {
                const auto box = sourceClip(f, 2 * side);
                assert(box && box->right <= side && box->bottom <= side);
                if (quad->at(0) == first->at(1) || quad->at(0) == first->at(3)) ++neighbors;
            }
            for (int j = 0; j < 4; ++j) {
                const auto a = (*quad)[j], b = (*quad)[(j+1)%4];
                total += (a.x*b.y - b.x*a.y) / 2;
            }
        }
        assert(neighbors == 2 && std::abs(total - side * side) < 1e-6);
    }
    Feature polygon;
    polygon.kind = Kind::polygon;
    polygon.starts = {0};
    polygon.points = {{0, 0}, {256, 0}, {256, 256}, {0, 256}};
    const Draw order[]{{&polygon, 1, 1, 0}};
    double area = 0;
    for (const auto& fragment : *plan) {
        const double size = fragment.key == parent ? 512 : 128;
        const auto clip = sourceClip(fragment, size);
        assert(clip);
        const auto batches = tessellateBatches(order, 256, size, {1024, 1024, 1024}, *clip);
        assert(batches && batches->size() == 1);
        for (int i = 0; i < 180; ++i) {
            PlaneTransform view{{{0, .1 + i * .001}, {0, .3}}, 256 * std::exp2(i / 90.)};
            const auto corners = projectFragment(fragment, 1, view, i);
            assert(corners);
            HybridFrame frame(16);
            TilePose pose;
            pose.fragment = FragmentProjection{*clip, *corners};
            assert(frame.geometry(batches->front(), 1, pose, 1));
            for (const auto& corner : *corners) {
                bool exact = false;
                for (const auto& q : frame.quads()) {
                    for (int j = 0; j < 8; j += 2)
                        exact |= q.xy[j] == float(corner.x) && q.xy[j+1] == float(corner.y);
                }
                assert(exact);
            }
        }
        for (auto& t : batches->front().triangles()) {
            area += ((t.b.x-t.a.x)*(t.c.y-t.a.y) - (t.b.y-t.a.y)*(t.c.x-t.a.x)) / 2;
        }
    }
    assert(area == 256 * 256);
    const auto boundary = 1LL << 50;
    int hits = 0;
    for (const auto& fragment : *plan) hits += ownsAnchor(fragment, boundary, boundary);
    assert(hits == 1 && !ownsAnchor(plan->front(), boundary, boundary));
    assert(!sourceClip({child, {0, 0, boundary + 1, boundary}, false}, 256));
    assert(!projectFragment(plan->front(), -1, {}, 0));
    const auto max = (1LL << 52) - 1;
    const TileFragment distant{{"base", 52, max, max}, {max, max, max+1, max+1}, false};
    const auto far = projectFragment(distant, 52, {{{max, 0}, {max, 0}}, 256}, 0);
    assert(far && (far->at(2) == LocalPoint{256, 256}));
}
