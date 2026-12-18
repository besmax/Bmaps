/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/hybrid_frame.hpp"

#include <cassert>

using namespace mir;
using namespace mir::mvt;

int main() {
    Polygon square{31, {{{0, 0}, {10, 0}, {10, 10}, {0, 10}}}, .5};
    const auto mesh = PolygonMesh::make({&square, 1}, {0, 0, 10, 10}).value();
    const mir_raster_quad raster{1, {0,0, 100,0, 100,100, 0,100}, {0,0, 1,0, 1,1, 0,1}, 255};
    const mir_raster_quad label{4, {10,10, 25,10, 25,20, 10,20}, {0,0, 1,0, 1,1, 0,1}, 255};
    for (int step = 0; step < 100; ++step) {
        const double dx = 10 + step / 8.;
        HybridFrame frame(6);
        assert(frame.image(raster));
        assert(frame.geometry(mesh, 2, {{dx, 10}, 2, 0}, .5));
        assert(frame.image(raster));
        assert(frame.pick({dx+5, 15}) == 31);
        assert(frame.image(label, 77));
        assert(frame.pick({15, 15}) == 77);
        assert(frame.pick({dx+5, 26}) == 31);
        assert(!frame.pick({dx-1, 26}));
        const auto batch = frame.quads();
        assert(batch.size() == 5 && batch[0].slot == 1 && batch[1].slot == 2 &&
               batch[2].slot == 2 && batch[3].slot == 1 && batch[4].slot == 4);
        assert(batch[1].opacity == 64 && batch[1].xy[4] == batch[1].xy[6]);
        assert(!frame.geometry(mesh, 2, {}, 1));
        assert(frame.quads().size() == 5);
    }
    HybridFrame mirrored(2);
    const mir_raster_quad reverse{1, {0,0, 0,100, 100,100, 100,0}, {}, 255};
    assert(mirrored.image(reverse, 18));
    assert(mirrored.pick({25, 50}) == 18);
    auto overflow = reverse;
    overflow.xy[0] = std::numeric_limits<float>::max();
    assert(!mirrored.image(overflow));
    HybridFrame rotated(4);
    assert(rotated.geometry(mesh, 2, {{20, 20}, 1, 90}, 1));
    assert(rotated.pick({15, 25}) == 31 && !rotated.pick({25, 25}));
    assert(rotated.geometry(mesh, 2, {}, 0));
    assert(!rotated.pick({5, 5}));
    assert(!rotated.geometry(mesh, 64, {}, 1));
}
