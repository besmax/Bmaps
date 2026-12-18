/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include <cassert>
#include <vector>
#include <limits>

int main() {
    std::vector<float> paths{
        -1,4, -1,-1, 2,-1, 2,2, -1,2,
        -1,4, .25,.25, .25,.75, .75,.75, .75,.25,
        2,3, -.5,.5, .5,.5, .5,1.5,
    };
    int32_t rules[]{0xff,0,0, 0,0xff0000,0, 1,0x00ff00,6000};
    std::vector<uint8_t> image(512*512*4);
    auto render = [&](int scale, int x) {
        return mir_vector_render(paths.data(), paths.size(), rules, 9, scale, x, 0, image.data(), image.size());
    };
    auto pixel = [&](int x, int y) {
        auto p = &image[(y*512+x)*4];
        assert(p[3] == 255);
        return (p[0]<<16) | (p[1]<<8) | p[2];
    };
    assert(render(1,0));
    assert(pixel(0,0)==0xff0000 && pixel(511,511)==0xff0000);
    assert(pixel(128,128)==0xff && pixel(127,128)==0xff0000);
    assert(pixel(0,256)==0xff00 && pixel(257,254)==0xff00 && pixel(260,254)==0xff);
    assert(render(2,1) && pixel(10,300)==0xff && pixel(300,300)==0xff0000);
    assert(!render(2,2));
    paths.pop_back();
    assert(!render(1,0));
    paths.push_back(std::numeric_limits<float>::quiet_NaN());
    assert(!render(1,0));
    paths.clear();
    for (int i=0;i<2000;++i) paths.insert(paths.end(), {-1,3, 0,0, 1,1, 1,0});
    assert(!render(1,0));
}
