/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/symbol_frame.hpp>

#undef NDEBUG
#include <cassert>
#include <cmath>
#include <limits>

namespace {
using namespace mir;
constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 7, 0, {0, 0, 0, 0}, 100, 0};
constexpr LocalPoint viewport{400, 200};
constexpr auto bounds = [](const Symbol&) { return SymbolBox{-5, -12, 5, 0}; };
constexpr Symbol pin{9, 1, {}, {}, {44, 2}};
constexpr auto approximate = PickPolicy::Approximate;

void interrupted() {
    SymbolLayer layer;
    SymbolHistory frames(2);
    assert(frames.attach(1));
    assert(layer.apply({&pin, 1}, {}, {}) == 1);
    assert(layer.animate(9, {{1, 0}, {}}, {2, 180, .5}, 0, 100));
    auto midway = layer.sample({1, 1}, 50, camera, viewport, bounds);
    assert(midway && midway->items.size() == 1);
    const auto& item = midway->items.front();
    assert(item.symbol.artwork == pin.artwork && item.symbol.pose.scale == 1.5);
    assert(item.anchor.x == 250 && item.anchor.y == 100);
    const auto screen = item.project({2, -10});
    assert(std::abs(std::abs(screen.x - 250) - 15) < 1e-8);
    assert(frames.submit(midway));
    assert(!frames.pick(1, screen));
    auto guess = frames.pick(1, screen, approximate);
    assert(guess && !guess->confirmed && guess->hit == 9 && guess->key == midway->key);
    assert(layer.animate(9, {}, {}, 50, 50));
    auto resumed = layer.sample({1, 2}, 50, camera, viewport, bounds);
    assert(resumed && resumed->items[0].symbol == item.symbol);
    auto end = layer.sample({1, 3}, 100, camera, viewport, bounds);
    assert(end && end->items[0].symbol == pin && frames.submit(end));
    assert(frames.confirm({1, 1}));
    auto shown = frames.pick(1, screen);
    assert(shown && shown->confirmed && shown->key == midway->key && shown->hit == 9);
    auto latest = frames.pick(1, screen, approximate);
    assert(latest && !latest->confirmed && !latest->hit && latest->key == end->key);
    assert(!frames.confirm({1, 2}) && frames.confirm(end->key));
    assert(!frames.confirm(midway->key));
    assert(!frames.pick(1, screen).value().hit);
    assert(frames.pick(1, {200, 99}).value().hit == 9);
    assert(!frames.pick(1, {200, 99}, approximate).value().confirmed);
}

void overlapAndCamera() {
    SymbolLayer layer;
    SymbolHistory frames(2);
    auto high = pin, tie = pin, hidden = pin, zero = pin;
    high.id = 1;
    high.z = 2;
    tie.id = 12;
    hidden.id = 13;
    hidden.pose.alpha = 0;
    zero.id = 14;
    zero.pose.scale = 0;
    const Symbol all[]{tie, high, pin, hidden, zero};
    assert(layer.apply(all, {}, {}) == 5);
    auto rotated = camera;
    rotated.center.tile_x = -1;
    rotated.clockwise_degrees = 90;
    assert(frames.attach(7));
    auto f = layer.sample({7, 1}, 0, rotated, viewport, bounds);
    assert(f && f->camera.revision == 7 && frames.submit(f));
    const SymbolId remove[]{1};
    assert(layer.apply({}, {}, remove) == 1);
    assert(frames.confirm(f->key));
    assert(frames.pick(7, {200, 199}).value().hit == 1);
    assert(!frames.pick(7, {200, 99}).value().hit);
    auto second = layer.sample({7, 2}, 1, camera, viewport, bounds);
    assert(frames.submit(second) && frames.confirm(second->key));
    assert(frames.pick(7, {195, 88}).value().hit == 12);
    assert(!frames.pick(7, {205, 99}).value().hit);
    assert(!frames.pick(7, {200, 100}).value().hit);
    assert(!frames.pick(7, {NAN, 1}));
}

void lifecycle() {
    SymbolLayer layer;
    SymbolHistory frames(2);
    auto make = [&](uint64_t revision) { return layer.sample({2, revision}, 0, camera, viewport, bounds); };
    assert(!frames.attach(0) && frames.attach(2));
    assert(!frames.confirm({2, 1}) && !frames.pick(2, {}, approximate));
    assert(frames.submit(make(1)) && frames.confirm({2, 1}));
    assert(frames.submit(make(2)) && !frames.submit(make(2)));
    assert(frames.submit(make(3)) && !frames.pick(2, {}));
    assert(!frames.confirm({2, 1}) && frames.confirm({2, 2}));
    assert(frames.lost({2, 3}) && !frames.pick(2, {}));
    assert(!frames.confirm({2, 2}) && !frames.confirm({2, 3}));
    assert(frames.submit(make(4)) && frames.confirm({2, 4}));
    assert(!frames.lost({2, 3}) && frames.pick(2, {}).value().confirmed);
    assert(frames.submit(make(5)) && frames.submit(make(6)));
    assert(frames.dropped({2, 6}));
    assert(!frames.confirm({2, 6}) && !frames.submit(make(6)));
    assert(frames.confirm({2, 5}));
    assert(!frames.dropped({2, 5}) && frames.pick(2, {}).value().confirmed);
    assert(frames.submit(make(7)) && frames.dropped({2, 7}));
    assert(frames.pick(2, {}).value().key.revision == 5);
    assert(!frames.pick(2, {}, approximate));
    assert(!frames.attach(2) && frames.attach(3));
    assert(!frames.pick(2, {}) && !frames.pick(3, {}, approximate));
    assert(!frames.confirm({2, 4}) && !frames.submit(make(5)));
    auto next = layer.sample({3, 1}, 0, camera, viewport, bounds);
    assert(frames.submit(next) && !frames.confirm({2, 1}) && frames.confirm({3, 1}));
    frames.detach();
    assert(!frames.pick(3, {}) && !frames.attach(3));
}

void exactEdgesAndUpdates() {
    SymbolLayer layer;
    auto rotated = pin;
    rotated.pose.rotationDegrees = 90;
    assert(layer.apply({&rotated, 1}, {}, {}) == 1);
    auto first = layer.sample({4, 1}, 0, camera, viewport, bounds);
    assert(first && !first->items[0].contains({200, 99}));
    assert(first->items[0].contains({212, 95}));
    assert(layer.animate(pin.id, {{1, 0}, {}}, pin.pose, 0, 100));
    assert(layer.active(50));
    assert(layer.apply({}, {&rotated, 1}, {}) == 1);
    assert(!layer.active(50));
    assert(layer.animate(pin.id, pin.position, pin.pose, 50, 50));
    assert(layer.sample({4, 2}, 100, camera, viewport, bounds));
    assert(!layer.active(100) && layer.apply({}, {&pin, 1}, {}) == 0);
    assert(!layer.animate(pin.id, {}, {}, 99, 1));
    assert(!layer.sample({4, 3}, 99, camera, viewport, bounds));
}

void fractionalEdges() {
    SymbolLayer layer;
    auto small = pin;
    small.pose = {.2, 90, 1};
    assert(layer.apply({&small, 1}, {}, {}) == 1);
    auto frame = layer.sample({1, 1}, 0, camera, viewport, bounds);
    const auto& item = frame->items.at(0);
    const auto top = item.project({0, -12});
    assert(item.contains(top));
    assert(!item.contains({std::nextafter(top.x, INFINITY), top.y}));
    assert(!item.contains(item.project({0, 0})));
    assert(item.contains(item.project({-5, -12})));
    assert(!item.contains(item.project({5, -12})));
    assert(layer.animate(pin.id, pin.position, pin.pose, 0, 100));
    assert(layer.apply({}, {&pin, 1}, {}) == 1);
    assert(!layer.active(1));
    assert(layer.sample({1, 2}, 1, camera, viewport, bounds)->items.at(0).symbol == pin);
    for (double angle : {0., 33., 90., 180., 270., 333.}) {
        small.pose = {.17, angle, 1};
        assert(layer.apply({}, {&small, 1}, {}));
        auto snapshot = layer.sample({1, 3}, 2, camera, viewport, bounds);
        const auto& rotated = snapshot->items.at(0);
        assert(rotated.contains(rotated.project({-5, -12})));
        assert(rotated.contains(rotated.project({0, -12})));
        assert(!rotated.contains(rotated.project({5, -6})));
        assert(!rotated.contains(rotated.project({0, 0})));
    }
}

void rejectionAndReuse() {
    SymbolLayer layer;
    assert(layer.apply({&pin, 1}, {}, {}) == 1);
    assert(!layer.animate(3, {}, {}, 0, 100));
    assert(layer.animate(9, {{1, 0}, {}}, {}, 0, 100));
    const SymbolId missing[]{88}, remove[]{9};
    assert(!layer.apply({}, {&pin, 1}, missing));
    auto half = layer.sample({1, 1}, 50, camera, viewport, bounds);
    assert(half && half->items[0].anchor.x == 250);
    assert(!layer.sample({1, 2}, 51, camera, {}, bounds));
    assert(!layer.sample({1, 2}, 51, camera, viewport, [](auto&) { return SymbolBox{}; }));
    assert(layer.apply({}, {}, remove) == 1 && layer.apply({&pin, 1}, {}, {}) == 1);
    auto reset = layer.sample({1, 2}, 75, camera, viewport, bounds);
    assert(reset && reset->items[0].symbol == pin);
}
}

int main() {
    interrupted();
    overlapAndCamera();
    lifecycle();
    fractionalEdges();
    exactEdgesAndUpdates();
    rejectionAndReuse();
}
