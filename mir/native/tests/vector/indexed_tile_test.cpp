/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include <mir/geometry/polygon.hpp>
#include <bit>
#include <cassert>
#include <cstdio>
#include <fstream>
#include <iterator>
#include <limits>

namespace {
using Bytes = std::vector<uint8_t>;
using Paths = std::vector<float>;
using Rules = std::vector<int32_t>;

int pack(const Paths& paths, const Rules& rules, Bytes& bytes, int scale = 1, int x = 0, int y = 0) {
    return mir_vector_indexed(paths.data(), paths.size(), rules.data(), rules.size(),
                              scale, x, y, bytes.data(), bytes.size());
}

uint32_t word(const Bytes& data, size_t i) {
    return data.at(i) | data.at(i+1) << 8 | data.at(i+2) << 16 | uint32_t(data.at(i+3)) << 24;
}

struct Triangle {
    mir::LocalPoint a,b,c;
    uint32_t color;
};

std::vector<Triangle> unpack(const Bytes& data, int used) {
    assert(used > 0 && "unexpected fallback");
    const auto vertices = word(data, 0), indices = word(data, 4);
    assert(vertices >= 4 && vertices <= 65535 && indices >= 6 && indices % 3 == 0);
    size_t cursor = 8 + 12 * vertices;
    assert(cursor + 2 * indices == size_t(used));
    std::vector<Triangle> triangles;
    while (cursor < size_t(used)) {
        Triangle triangle{};
        for (auto point : {&triangle.a, &triangle.b, &triangle.c}) {
            unsigned index = data.at(cursor) | data.at(cursor+1) << 8;
            cursor += 2;
            assert(index < vertices);
            size_t offset = 8 + 12 * index;
            *point = {std::bit_cast<float>(word(data, offset)), std::bit_cast<float>(word(data, offset+4))};
            assert(point->x >= 0 && point->x <= 1 && point->y >= 0 && point->y <= 1);
            const auto color = word(data, offset+8);
            assert(color >> 24 == 255);
            if (point == &triangle.a) triangle.color = color;
            assert(triangle.color == color);
        }
        triangles.push_back(triangle);
    }
    return triangles;
}

void compare(const Paths& paths, const Rules& rules, int scale, int x, int y) {
    Bytes packed(1<<20), image(512*512*4);
    const auto used = pack(paths, rules, packed, scale, x, y);
    if (!used) std::fprintf(stderr, "Fallback for %zu path floats at child %d/%d/%d\n", paths.size(), scale, x, y);
    const auto triangles = unpack(packed, used);
    assert(mir_vector_render(paths.data(), paths.size(), rules.data(), rules.size(),
                             scale, x, y, image.data(), image.size()));
    for (int row = 0; row < 512; ++row) {
        for (int column : {0, 3, 48, 127, 128, 255, 256, 383, 384, 511}) {
            uint32_t pixel = 0;
            for (auto t : triangles) {
                if (mir::PolygonMesh::contains(t.a,t.b,t.c, {(column+.5)/512,(row+.5)/512})) pixel = t.color;
            }
            assert(pixel == word(image, (row*512 + column)*4));
        }
    }
}

void background() {
    Bytes bytes(68, 0xcc);
    const Rules rules{0x123456,0,0};
    const auto triangles = unpack(bytes, pack({}, rules, bytes));
    assert(triangles.size() == 2 && triangles.front().color == 0xff563412);
    bytes.pop_back();
    auto before = bytes;
    assert(!pack({}, rules, bytes) && bytes == before);
}

void coverage() {
    Paths paths{
        -1,4, -1,-1, 2,-1, 2,2, -1,2,
        -1,4, .25,.25, .25,.75, .75,.75, .75,.25,
         2,2, -1,.375, 2,.375,
         2,2, -1,.625, 2,.625,
         2,2, -1,.501953125, 2,.501953125,
        -3,4, .5,0, 1,0, 1,1, .5,1,
    };
    Rules rules{0x123456,0,0, 0,0xaabbcc,0, 1,0xff0000,8000, 2,0xffff,0, 1,0xff00,4000};
    compare(paths, rules, 1, 0, 0);
    compare(paths, rules, 2, 1, 0);
    compare(paths, rules, 2, 0, 1);
    std::swap(paths[14], paths[18]);
    std::swap(paths[15], paths[19]);
    compare(paths, rules, 1, 0, 0);
}

void overlappingFills() {
    Paths paths{
        -1,4, 0,0, .75,0, .75,1, 0,1,
        -1,4, .25,0, 1,0, 1,1, .25,1,
    };
    const Rules rules{0,0,0, 0,0x765432,0};
    compare(paths, rules, 1, 0, 0);
    // The hole only cancels the left contour. The two exteriors cross.
    paths.insert(paths.begin()+10, {-1,4, .0625,.25, .0625,.75, .125,.75, .125,.25});
    compare(paths, rules, 1, 0, 0);
    // Opposite rings sharing a diagonal have disjoint interiors.
    paths = {-1,3, 0,0, 1,0, 1,1, -1,3, 0,0, 0,1, 1,1};
    compare(paths, rules, 1, 0, 0);
    Paths disjoint;
    for (int i = 0; i < 256; ++i) {
        float x = i/256.f;
        disjoint.insert(disjoint.end(), {-1,4, x,0, x+1/512.f,0, x+1/512.f,1, x,1});
    }
    Bytes bytes(1<<20);
    const auto triangles = unpack(bytes, pack(disjoint, rules, bytes));
    assert(triangles.size() == 514);
}

void bufferedChild() {
    Paths paths{-1,604};
    for (int i = 0; i <= 600; ++i) {
        paths.push_back(i/1024.f);
        paths.push_back(i%2 ? .125f : .25f);
    }
    paths.insert(paths.end(), {1,.25, 1,1, 0,1, -1,4, .625,.625, .625,.875, .875,.875, .875,.625});
    compare(paths, {0,0,0, 0,0x469bdd,0}, 2, 1, 1);
}

void denseRoads() {
    Paths paths;
    for (int i = 0; i < 256; ++i) {
        const auto axis = (i+.5f)/256;
        paths.insert(paths.end(), {1,3, -.25,axis, .5,axis, 1.25,axis,
                                   1,3, axis,-.25, axis,.5, axis,1.25});
    }
    Bytes bytes(1<<20);
    const Rules rules{0,0,0, 0,0x765432,1500, 0,0x224466,1000};
    const auto triangles = unpack(bytes, pack(paths, rules, bytes));
    assert(triangles.size() > 16000);
    assert(triangles[2].color == 0xff325476 && triangles.back().color == 0xff664422);
}

// Optional local OpenFreeMap inputs exercise real road networks without redistributing tiles.
void savedRoads(const char* path) {
    std::ifstream input(path, std::ios::binary);
    assert(input);
    Bytes bytes(std::istreambuf_iterator<char>(input), {}), labels(16897), packed(1<<20);
    Paths data(1<<20), paths;
    constexpr char layer[] = "transportation";
    int used = mir_vector_paths(bytes.data(), bytes.size(), reinterpret_cast<const int8_t*>(layer), sizeof(layer),
                                data.data(), data.size(), labels.data(), labels.size());
    assert(used >= 0);
    int lines = 0;
    for (int i = 0; i < used;) {
        int count = int(data[i+2]);
        if (data[i+1] == 2) {
            paths.insert(paths.end(), {1, float(count)});
            paths.insert(paths.end(), data.begin()+i+3, data.begin()+i+3+2*count);
            ++lines;
        }
        i += 3+2*count;
    }
    if (!lines) return;
    const Rules rules{0xf5f3ea,0,0, 0,0xd5bc8d,4000, 0,0xfff8e6,2500};
    int drawn = 0, fallback = 0;
    for (int y = 0; y < 8; ++y) for (int x = 0; x < 8; ++x) {
        int result = pack(paths, rules, packed, 8, x, y);
        if (!result) ++fallback;
        else if (unpack(packed, result).size() > 2) ++drawn;
    }
    std::printf("%s: %d line paths, %d children with roads, %d fallbacks at scale 8\n", path, lines, drawn, fallback);
    assert(drawn > 0);
}

void fallback() {
    Bytes bytes(2<<20, 0xaa);
    const auto before = bytes;
    const Rules rules{0,0,0, 0,0xffffff,0, 1,0,4000};
    assert(!pack({}, {}, bytes));
    assert(!pack({}, {0,0,0, 0,0,64001}, bytes));
    assert(!pack({}, {0,0,0, 64,0,0}, bytes));
    assert(!pack({}, rules, bytes, 2, 2, 0));
    assert(!pack({}, rules, bytes, 9));
    assert(!pack({-1,3, 0,0, 0,1, 1}, rules, bytes));
    assert(!pack({1,2, 0,0, 1,std::numeric_limits<float>::infinity()}, rules, bytes));
    assert(!pack({-1,4, 0,0, 1,1, 0,1, 1,0}, rules, bytes));
    Paths roads{-1,3, 0,0, 1,0, 1,1};
    for (int i = 0; i < 2000; ++i) roads.insert(roads.end(), {2,2, .125,.25, .875,.75});
    assert(!pack(roads, rules, bytes));
    assert(bytes == before);
}
}

int main(int argc, char** argv) {
    background();
    coverage();
    overlappingFills();
    bufferedChild();
    denseRoads();
    fallback();
    for (int i = 1; i < argc; ++i) savedRoads(argv[i]);
}
