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
    for (int step : {2,4,8,16,32,64}) {
        int side = 512 / step;
        std::vector<uint8_t> small(side*side*4);
        assert(mir_vector_overview(paths.data(), paths.size(), rules, 9, 1, 0, 0, step, small.data(), small.size()));
        for (int y=0; y<side; ++y) for (int x=0; x<side; ++x) for (int c=0; c<4; ++c) {
            unsigned sum = 0;
            for (int j=0; j<step; ++j) for (int i=0; i<step; ++i)
                sum += image[((y*step+j)*512 + x*step+i)*4+c];
            assert(small[(y*side+x)*4+c] == (sum + step*step/2)/(step*step));
        }
        assert(!mir_vector_overview(paths.data(), paths.size(), rules, 9, 1, 0, 0, step, small.data(), small.size()-1));
    }
    for (int step : {-2,0,1,3,128})
        assert(!mir_vector_overview(paths.data(), paths.size(), rules, 9, 1, 0, 0, step, image.data(), image.size()));
    std::vector<uint8_t> child(32*32*4);
    auto overview = [&](int x, int y, uint8_t* output, size_t size) {
        return mir_vector_overview(paths.data(), paths.size(), rules, 9, 2, x, y, 16, output, size);
    };
    assert(!overview(0,0,nullptr,child.size()));
    assert(!overview(0,0,child.data(),child.size()+1));
    assert(!overview(2,0,child.data(),child.size()));
    assert(!overview(0,-1,child.data(),child.size()));
    assert(overview(1,0,child.data(),child.size()));
    assert(child[(18*32)*4+2] == 255 && child[(18*32+18)*4] == 255);
    assert(render(2,1) && pixel(10,300)==0xff && pixel(300,300)==0xff0000);
    // Disjoint strokes at opposite corners touch only the first and last pixel rows.
    const std::vector<float> lines{2,2, 0,0, .125,0, 2,2, .875,1, 1,1};
    assert(mir_vector_render(lines.data(), lines.size(), rules, 9, 1, 0, 0, image.data(), image.size()));
    assert(pixel(0,0)==0xff00 && pixel(511,511)==0xff00);
    assert(pixel(511,0)==0xff && pixel(0,511)==0xff && pixel(256,256)==0xff);
    // Subpixel boundaries, including a partial final pixel at the right edge.
    auto stripe = [&](int start, int end, int repeats) {
        float a = start / 2048.f, b = end / 2048.f;
        std::vector<float> bars;
        for (int i=0; i<repeats; ++i)
            bars.insert(bars.end(), {-1,4, a,0, b,0, b,.5f, a,.5f});
        assert(mir_vector_render(bars.data(), bars.size(), rules, 6, 1, 0, 0, image.data(), image.size()));
        for (int x=0; x<512; ++x) {
            int n = 0;
            for (int i=x*4; i<x*4+4; ++i) n += start <= i && i < end;
            assert(pixel(x,255) == (((255*n+2)/4)<<16 | (255*(4-n)+2)/4));
            assert(pixel(x,256) == 0xff);
        }
    };
    stripe(1,3,1);
    stripe(2,5,1);
    stripe(1,11,1);
    stripe(2045,2048,1);
    stripe(1,2048,32);
    assert(!render(2,2));
    paths.pop_back();
    assert(!render(1,0));
    paths.push_back(std::numeric_limits<float>::quiet_NaN());
    assert(!render(1,0));
    paths.clear();
    for (int i=0;i<2000;++i) paths.insert(paths.end(), {-1,3, 0,0, 1,1, 1,0});
    assert(!render(1,0));
}
