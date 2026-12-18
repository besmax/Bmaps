/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/geometry_cache.hpp"
#include <cassert>

using namespace mir::mvt;

struct Buffer {
    static inline int live{};
    Buffer() { ++live; }
    ~Buffer() { --live; }
};

int main() {
    GeometryCache<Buffer> cache({4096, 100}, 80, 60);
    GeometryKey a{{"roads", 12, 4, 8}, 1, 2};
    auto b = a;
    b.tile.x++;
    auto source = a;
    source.revision++;
    auto mesh = a;
    mesh.variant++;
    auto decode = [] { return decodeGeometry({}).tile; };
    auto upload = [](const GeometryTile&) { return std::make_unique<Buffer>(); };
    assert(!cache.store(a, decode(), true));
    assert(cache.store(a, decode(), false));
    assert(cache.store(b, decode(), false));
    assert(!cache.find(source) && !cache.find(mesh));
    auto* original = cache.find(a);
    assert(original && !cache.store(a, decode(), false));
    assert(cache.begin(1, 1));
    assert(!cache.acquire(a, 81, 60, upload));
    assert(!cache.acquire(a, 40, 61, upload));
    assert(!cache.acquire(a, 40, 60, [](auto&) { return std::unique_ptr<Buffer>{}; }));
    assert(!cache.gpuBytes() && !cache.stagingBytes());
    assert(cache.begin(1, 2));
    auto* first = cache.acquire(a, 40, 60, upload);
    assert(first && cache.acquire(a, 40, 60, upload) == first);
    assert(!cache.begin(1, 2) && !cache.acquire(b, 40, 30, upload));
    assert(!cache.begin(2, 1));
    assert(cache.begin(1, 3));
    assert(!cache.acquire(b, 41, 30, upload));
    assert(!cache.acquire(b, 40, 60, upload));
    assert(cache.acquire(a, 40, 60, upload) == first);
    cache.complete(1, 2);
    assert(cache.stagingBytes() == 0 && cache.gpuBytes() == 60);
    cache.trim();
    assert(Buffer::live == 1 && !cache.find(b));
    cache.complete(1, 3);
    assert(!Buffer::live && !cache.cpuBytes());
    assert(cache.store(a, decode(), false) && cache.store(b, decode(), false));
    assert(cache.begin(1, 4) && cache.acquire(a, 40, 60, upload));
    cache.complete(1, 4);
    assert(cache.begin(1, 5) && cache.acquire(b, 40, 60, upload));
    assert(Buffer::live == 1 && cache.find(a));
    auto* retained = cache.find(b);
    cache.resetDevice(2);
    assert(!Buffer::live && cache.find(b) == retained && !cache.stagingBytes());
    assert(!cache.begin(1, 6) && cache.begin(2, 1));
    assert(cache.acquire(b, 40, 60, upload));
    cache.complete(1, 9);
    assert(cache.stagingBytes() == 40);
    cache.complete(2, 1);
    cache.trim();
    assert(!Buffer::live);
    GeometryCache<Buffer> tiny({1, 1}, 1, 1);
    assert(!tiny.store(a, decode(), false));
}
