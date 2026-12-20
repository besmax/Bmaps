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

    GeometryCache<Buffer> pressure({4096,100}, 100, 200);
    assert(pressure.store(a, decode(), false));
    assert(pressure.store(b, decode(), false));
    assert(pressure.store(mesh, decode(), false));
    assert(pressure.begin(1,1));
    auto* warm = pressure.acquire(a, 10, 40, upload);
    assert(warm);
    pressure.complete(1,1);
    assert(pressure.begin(1,2));
    auto* pinned = pressure.acquire(b, 10, 60, upload);
    assert(pinned);
    assert(!pressure.acquire(mesh, 10, 50, upload));
    assert(pressure.gpuBytes() == 100 && Buffer::live == 2);
    assert(pressure.acquire(a, 10, 40, upload) == warm);
    pressure.trim();
    assert(!pressure.find(b));
    assert(pressure.store(b, decode(), false));
    assert(pressure.acquire(b, 10, 60, upload) == pinned);
    pressure.complete(1,2);
    assert(pressure.find(b) && pressure.gpuBytes() == 60);
    pressure.trim();

    const auto charge = cache.cpuBytes();
    assert(charge == 0);
    assert(cache.store(a, decode(), false));
    const auto unit = cache.cpuBytes();
    GeometryCache<Buffer> full({unit*2,100},100,100);
    assert(full.store(a, decode(), false) && full.store(b, decode(), false));
    assert(full.begin(1,1) && full.acquire(b,10,40,upload));
    auto large = a;
    large.tile.layer += "extra";
    assert(!full.store(large, decode(), false));
    assert(full.find(a) && full.find(b));
    full.complete(1,1);
}
