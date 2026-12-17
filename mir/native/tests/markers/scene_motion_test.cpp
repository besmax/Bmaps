/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/scene_motion.hpp>
#include <mir/markers/symbol_frame.hpp>
#include <mir/geometry/track_reveal.hpp>

#undef NDEBUG
#include <cassert>
#include <cmath>
#include <limits>

namespace {
using namespace mir;
constexpr Symbol pin{7, 3, {{0, .25}, {}}, {1, 350, 1}, {18, 1}};
constexpr mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 7, 0, {}, 10, 0};
constexpr LocalPoint viewport{400, 200};
constexpr auto bounds = [](const Symbol&) { return SymbolBox{-5, -12, 5, 0}; };

void replay() {
    SceneMotion motion(pin, 0);
    Symbol end = pin;
    end.position.x.tile = 2;
    end.pose = {2, 10, .5};
    end.artwork.revision++;
    assert(!motion.active(0));
    assert(motion.retarget(end, 1, 10, {100}));
    assert(motion.sample(10)->symbol == pin);
    auto half = motion.sample(60);
    assert(half && half->symbol.position.x.tile == 1 && half->symbol.position.x.fraction == .25);
    assert(half->symbol.pose.scale == 1.5 && half->symbol.pose.alpha == .75);
    assert(std::remainder(half->symbol.pose.rotationDegrees, 360.) == 0);
    assert(half->reveal == .5 && half->imageCount == 2);
    assert(half->images[0].artwork == pin.artwork && half->images[1].artwork == end.artwork);
    assert(half->images[0].weight == .5 && half->images[1].weight == .5);
    assert(motion.active(109) && !motion.active(110));
    const auto final = motion.sample(110);
    assert(final && final->symbol == end && final->reveal == 1 && final->imageCount == 1);
    assert(motion.sample(INT64_MAX) == final);
}

void interruptsAndFreezes() {
    SceneMotion motion(pin);
    Symbol second = pin;
    second.artwork.id++;
    second.pose.scale = 3;
    assert(motion.retarget(second, 0, 0, {100, .25, true}));
    auto shown = motion.sample(32);
    Symbol third = pin;
    third.artwork.id += 2;
    assert(motion.retarget(third, .75, 32, {80}));
    assert(motion.sample(32) == shown);
    auto interrupted = motion.sample(72);
    assert(interrupted && interrupted->imageCount == 3 && interrupted->images[2].weight == .5);
    assert(motion.cancel(72) && !motion.active(72));
    assert(motion.sample(1000) == interrupted);
    assert(motion.retarget(third, 1, 1000, {100, .5, true, true}));
    assert(!motion.active(1000) && motion.sample(1000)->symbol == third);
    assert(motion.sample(1000)->imageCount == 1 && motion.sample(1000)->reveal == 1);
    assert(motion.retarget(third, 1, 1000, {600}));
    assert(!motion.active(1000));
}

void fixedAnchorAndHistory() {
    SymbolLayer layer;
    assert(layer.apply({&pin, 1}, {}, {}));
    assert(layer.transition(pin, 0, {100, .5}));
    const auto pulse = layer.sample({1, 1}, 50, camera, viewport, bounds);
    assert(pulse && pulse->items.size() == 1 && pulse->items[0].symbol.pose.scale == 1.5);
    assert(pulse->items[0].symbol.position == pin.position);
    assert(layer.sample({1, 2}, 100, camera, viewport, bounds)->items[0].symbol == pin);
    assert(!layer.active(100));
    auto end = pin;
    end.pose.scale = 2;
    end.artwork.revision++;
    auto immediate = layer;
    assert(immediate.transition(end, 100, {100}));
    assert(immediate.cancel(pin.id, 100));
    auto source = immediate.sample({1, 3}, 101, camera, viewport, bounds);
    assert(source && source->items.front().symbol.artwork == pin.artwork);
    assert(layer.transition(end, 100, {100, 0, true}));
    bool overshot = false;
    for (int time = 101; time <= 150; ++time) {
        const auto frame = layer.sample({1, std::uint64_t(time)}, time, camera, viewport, bounds);
        assert(frame);
        for (const auto& item : frame->items) {
            assert(item.symbol.id == pin.id && item.project({}) == pulse->items[0].anchor);
            overshot |= item.symbol.pose.scale > 2;
        }
    }
    assert(overshot);
    auto shown = layer.sample({1, 151}, 150, camera, viewport, bounds);
    assert(shown && shown->items.size() == 2);
    // Source-over must not punch a translucent hole through two opaque images.
    assert(shown->items[0].symbol.pose.alpha == 1 && shown->items[1].symbol.pose.alpha == .5);
    assert(layer.cancel(pin.id, 150) && !layer.active(150));
    auto frozen = layer.sample({1, 152}, 200, camera, viewport, bounds);
    assert(frozen && frozen->items.size() == 2);
    for (int i : {0, 1}) assert(frozen->items[i].symbol == shown->items[i].symbol);
    SymbolHistory history(1);
    assert(history.attach(1) && history.submit(shown) && history.confirm(shown->key));
    assert(history.pick(1, {202, 98})->hit == pin.id);
    auto resumed = layer;
    assert(resumed.animate(pin.id, end.position, end.pose, 200, 100));
    auto moved = resumed.sample({1, 154}, 300, camera, viewport, bounds);
    assert(moved && moved->items.size() == 1 && moved->items.front().symbol.artwork == end.artwork);
    assert(layer.transition(end, 200, {500, 0, false, true}));
    assert(!layer.active(200));
    auto settled = layer.sample({1, 153}, 200, camera, viewport, bounds);
    assert(settled && settled->items.size() == 1 && settled->items[0].symbol == end);
    assert(!layer.transition(pin, 199, {100}));
}

void pathReplay() {
    TrackBlocks track;
    for (int i = 0; i < 512; ++i) assert(track.append({}));
    assert(track.append({{2, 0}, {}}));
    assert(track.append({{8, 0}, {}}, true));
    assert(track.append({{14, 0}, {}}));
    const auto path = TrackReveal::prepare(track.snapshot());
    assert(path);
    SceneMotion motion(pin, 0);
    assert(motion.retarget(pin, 1, 0, {100}));
    assert(motion.active(50));
    for (int time : {0, 50, 100}) {
        float right = 0;
        auto stats = path->stroke(motion.sample(time)->reveal, camera, viewport, 2,
            [&](GpuPoint a, GpuPoint b, GpuPoint c) {
                for (auto v : {a, b, c}) right = std::max(right, v.x);
                assert(std::max({a.x, b.x, c.x}) <= 220 || std::min({a.x, b.x, c.x}) >= 280);
            });
        assert(stats && right == (time == 0 ? 0 : time == 50 ? 300 : 340));
    }
    for (double fraction : {.125, .25}) {
        float edge = 0;
        auto stats = path->stroke(fraction, camera, viewport, 2, [&](GpuPoint a, GpuPoint b, GpuPoint c) {
            edge = std::max({edge, a.x, b.x, c.x});
        });
        assert(stats && edge == (fraction == .125 ? 210 : 220));
    }
    assert(!path->stroke(NAN, camera, viewport, 2, [](auto, auto, auto) {}));
}

void samplingCadenceAndBlendLimit() {
    SceneMotion sparse(pin), dense(pin);
    auto next = pin;
    for (int step = 0; step < 3; ++step) {
        const auto start = step * 50;
        ++next.artwork.id;
        next.pose.scale += .5;
        assert(sparse.retarget(next, .5, start, {100, .25, true}));
        assert(dense.retarget(next, .5, start, {100, .25, true}));
        for (int tick = 1; tick < 50; ++tick) assert(dense.sample(start + tick));
        assert(sparse.sample(start + 50) == dense.sample(start + 50));
    }
    const auto frozen = sparse.sample(150);
    assert(frozen && frozen->imageCount == 4);
    ++next.artwork.id;
    assert(!sparse.retarget(next, 0, 150, {100}));
    assert(sparse.sample(160) == dense.sample(160));
    assert(sparse.retarget(pin, 0, 160, {100}));
    assert(sparse.sample(200)->imageCount == 4);
    assert(sparse.retarget(next, 0, 200, {0}));
    assert(!sparse.active(200) && sparse.sample(200)->symbol == next);
}

void legacyHandoff() {
    SymbolLayer layer;
    assert(layer.apply({&pin, 1}, {}, {}));
    assert(layer.animate(pin.id, {}, {2, 10, 1}, 0, 100));
    auto before = layer.sample({1, 1}, 30, camera, viewport, bounds);
    auto next = pin;
    ++next.artwork.id;
    assert(!layer.transition(next, 50, {100, NAN}));
    assert(layer.transition(next, 30, {100}));
    auto after = layer.sample({1, 2}, 30, camera, viewport, bounds);
    assert(before && after && before->items[0].symbol == after->items[0].symbol);
    assert(layer.animate(pin.id, pin.position, pin.pose, 80, 50));
    auto split = layer.sample({1, 3}, 80, camera, viewport, bounds);
    assert(split && split->items.size() == 2);
    assert(layer.apply({}, {&next, 1}, {}) == 1 && !layer.active(80));
    auto reset = layer.sample({1, 4}, 80, camera, viewport, bounds);
    assert(reset && reset->items.size() == 1 && reset->items[0].symbol == next);
}

void rejectedCommands() {
    SceneMotion motion(pin);
    assert(motion.retarget(pin, .25, 10, {100}));
    auto copy = motion;
    assert(!motion.retarget(pin, 0, 9, {1}));
    assert(!motion.retarget(pin, 0, INT64_MAX, {1}));
    assert(!motion.retarget(pin, NAN, 20, {1}));
    assert(!motion.retarget(pin, 0, 20, {-1}));
    assert(!motion.retarget(pin, 0, 20, {1, INFINITY}));
    auto other = pin;
    ++other.id;
    assert(!motion.retarget(other, 0, 20, {1}));
    assert(!motion.cancel(9));
    assert(motion.sample(60) == copy.sample(60));
    assert(!motion.cancel(59));
    assert(motion.sample(110) == copy.sample(110));
}
}

int main() {
    replay();
    interruptsAndFreezes();
    fixedAnchorAndHistory();
    pathReplay();
    samplingCadenceAndBlendLimit();
    legacyHandoff();
    rejectedCommands();
}
