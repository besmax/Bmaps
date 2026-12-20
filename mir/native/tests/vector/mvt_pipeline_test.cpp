/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/mvt_pipeline.hpp"

#include <cassert>

namespace {
using namespace mir;
using namespace mir::mvt;

struct Resource : Session::Resource {
    void initialize() override {}
};

constexpr std::uint8_t sample[] = {26, 19, 120, 2, 10, 1, 'a', 40, 128, 32, 18, 9, 8, 42, 24, 1, 34, 3, 9, 2, 3};

void coverage() {
    constexpr TileBounds mask[]{{1, 0, 1, 0}};
    const TileLevelView levels[]{{1, *TileMatrix::webMercator(1, 512, 512, true), {-1, 0, 1, 0}, mask}};
    const auto plan = planVisibleTiles(levels, 1, {}, {4, 20});
    assert(plan && plan->tiles.size() == 2);
    std::vector<TileDemand> demands{{{"raster", 1, 0, 0}, TilePriority::Detail}};
    appendDemand(demands, "roads", *plan);
    demands.back().priority = TilePriority::Prefetch;
    appendDemand(demands, "roads", *plan);
    assert(demands.size() == 2 && demands.back().priority == TilePriority::Uncovered);
    assert((demands[1].key == TileKey{"roads", 1, 1, 0}));
    const PlaneTransform view{{{-1, 0}, {0, 0}}, 512};
    assert((project(view, plan->tiles[0], {2048, -8}, 4096) == LocalPoint{256, -1}));
    assert((project(view, plan->tiles[1], {2048, -8}, 4096) == LocalPoint{1280, -1}));
    assert(!project(view, plan->tiles[0], {}, 0));

    Session session{std::make_unique<Resource>(), 1};
    session.attach(std::make_unique<Resource>());
    TileRequests queue(session, {8, 1, 0});
    assert(queue.update(session.work(), demands));
    auto worker = queue.next();
    assert(worker && worker->key() == demands[1].key && !queue.next());
    auto completion = worker->complete();
    auto result = decode(sample);
    session.setRevision(2);
    TileCache cache({8192, 256});
    assert(!publish(queue, completion, cache, 1, std::move(result), 64, 256));
    assert(cache.bytes() == TileBytes{});
    assert(queue.update(session.work(), demands));
    worker = queue.next();
    auto current = worker->complete();
    auto tile = publish(queue, current, cache, 2, decode(sample), 64, 256);
    assert(tile && tile->layers.size() == 1 && tile->key == demands[1].key);
    assert(cache.bytes().gpu == 256 && cache.bytes().staging == 64 && cache.bytes().decoded > 0);
    assert(!publish(queue, current, cache, 3, decode(sample), 0, 0));
    assert(cache.trim({0, 0}).empty());
    assert(cache.unpin(2) == TileUnpin::kept);
    assert(cache.trim({0, 0}).size() == 1);
    auto raster = queue.next();
    assert(raster && raster->key() == demands[0].key);
    assert(queue.accept(raster->complete()));
    assert(queue.update(session.work(), demands));
    assert(!publish(queue, queue.next()->complete(), cache, 4, decode(sample), 0, 257));
    assert(cache.bytes() == TileBytes{});
    assert(queue.update(session.work(), demands));
    const auto empty = publish(queue, queue.next()->complete(), cache, 5, decode({}), 0, 0);
    assert(empty && empty->layers.empty());
    assert(cache.unpin(5) == TileUnpin::kept);
    assert(cache.trim({0, 0}).size() == 1);
    assert(cache.admit(6, {0, 0, 0, 256}));
    assert(queue.update(session.work(), demands));
    const auto next = publish(queue, queue.next()->complete(), cache, 7, decode(sample), 0, 256);
    assert(next && next->releases.size() == 1 && next->releases[0].id == 6);
    assert(cache.unpin(7) == TileUnpin::kept);
    assert(queue.update(session.work(), demands));
    constexpr std::uint8_t corrupt[]{0};
    assert(!publish(queue, queue.next()->complete(), cache, 8, decode(corrupt), 0, 256));
    assert(cache.touch(7) && !cache.touch(8));
}
}

int main() {
    coverage();
}
