/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/symbol_motion.hpp>

#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <type_traits>

namespace {
using namespace mir;
#define CHECK(...) do { if (!(__VA_ARGS__)) { std::cerr << __LINE__ << " failed: " #__VA_ARGS__ << '\n'; std::abort(); } } while (false)

static_assert(!std::is_convertible_v<Symbol, SymbolMotion>);

constexpr Symbol start{73, -4, {{INT64_MAX - 1, .75}, {INT64_MIN + 1, .25}}, {0, 350, 0}, {8, 9}};
constexpr Symbol finish{73, -4, {{INT64_MAX, .75}, {INT64_MIN, .25}}, {2, 10, 1}, {8, 9}};

void easedMotion() {
    SymbolMotion motion(start);
    CHECK(!motion.sample(-1) && !motion.active(-1));
    CHECK(motion.sample(0) == start && !motion.active(0));
    CHECK(motion.retarget(finish.position, finish.pose, 10, 100));
    const auto& frames = motion;
    CHECK(!frames.sample(9) && !frames.active(9));
    CHECK(frames.sample(10) == start && frames.active(10));

    const auto quarter = frames.sample(35);
    CHECK(quarter && quarter->position == PlanePoint{{INT64_MAX - 1, .90625}, {INT64_MIN + 1, .09375}});
    CHECK(quarter->pose.scale == .3125 && quarter->pose.alpha == .15625);
    CHECK(std::remainder(quarter->pose.rotationDegrees - 353.125, 360.) == 0);
    const auto half = frames.sample(60);
    CHECK(half && half->position == PlanePoint{{INT64_MAX, .25}, {INT64_MIN, .75}});
    CHECK(half->id == start.id && half->z == start.z && half->artwork == start.artwork);
    CHECK(half->pose.scale == 1 && half->pose.alpha == .5);
    CHECK(std::remainder(half->pose.rotationDegrees, 360.) == 0);
    CHECK(frames.active(109) && !frames.active(110));
    CHECK(frames.sample(110) == finish && frames.sample(INT64_MAX) == finish);
}

void interruption() {
    SymbolMotion motion(finish);
    CHECK(motion.retarget(start.position, start.pose, 0, 100));
    const auto uninterrupted = motion;
    CHECK(motion.sample(5));
    CHECK(motion.retarget(finish.position, finish.pose, 25, 50));
    const auto displayed = uninterrupted.sample(25);
    CHECK(displayed && std::remainder(displayed->pose.rotationDegrees - 6.875, 360.) == 0);
    CHECK(motion.sample(25) == displayed);
    const auto half = motion.sample(50);
    CHECK(half && half->position == PlanePoint{{INT64_MAX, .671875}, {INT64_MIN, .328125}});
    CHECK(half->pose.scale == 1.84375 && half->pose.alpha == .921875);
    CHECK(std::remainder(half->pose.rotationDegrees - 8.4375, 360.) == 0);
    CHECK(motion.sample(75) == finish && !motion.active(75));
}

void continuousTurn() {
    Symbol initial = start;
    initial.pose.rotationDegrees = 170;
    SymbolMotion motion(initial);
    CHECK(motion.retarget(start.position, {0, -170, 0}, 0, 100));
    const auto before = motion.sample(49);
    const auto after = motion.sample(51);
    CHECK(before && after);
    const double change = after->pose.rotationDegrees - before->pose.rotationDegrees;
    CHECK(change > 0 && change < 1);
    CHECK(motion.retarget(after->position, after->pose, 51, 100));
    CHECK(!motion.active(51) && motion.sample(51) == after);
}

void rejectedCommands() {
    SymbolMotion motion(start);
    CHECK(!motion.retarget(finish.position, finish.pose, -1, 10));
    CHECK(motion.retarget(finish.position, finish.pose, 10, 100));
    const auto original = motion;
    const auto reject = [&](PlanePoint p, SymbolPose pose, std::int64_t now, std::int64_t duration) {
        CHECK(!motion.retarget(p, pose, now, duration));
        for (int time : {10, 50, 90, 110}) {
            CHECK(motion.sample(time) == original.sample(time));
            CHECK(motion.active(time) == original.active(time));
        }
    };
    reject(start.position, start.pose, 9, 1);
    reject(start.position, start.pose, 50, -1);
    reject(start.position, start.pose, INT64_MAX, 1);
    constexpr auto inf = std::numeric_limits<double>::infinity();
    constexpr auto nan = std::numeric_limits<double>::quiet_NaN();
    for (double bad : {-1., 1., inf, nan}) {
        reject({{INT64_MAX, bad}, start.position.y}, {}, 50, 20);
        reject({start.position.x, {INT64_MIN, bad}}, {}, 50, 20);
    }
    for (double bad : {-1., inf, nan}) {
        reject(start.position, {bad, 0, 1}, 50, 20);
        reject(start.position, {1, 0, bad}, 50, 20);
    }
    reject(start.position, {1, 0, 1.01}, 50, 20);
    reject(start.position, {1, inf, 1}, 50, 20);
    reject(start.position, {1, nan, 1}, 50, 0);
    reject({{INT64_MIN, 0}, start.position.y}, {}, 50, 20);
    reject({start.position.x, {INT64_MAX, 0}}, {}, 50, 20);
    CHECK(motion.retarget(start.position, start.pose, 11, 0));
    CHECK(motion.sample(11) == start && !motion.active(11));
}

void numericalLimits() {
    Symbol origin{};
    SymbolMotion motion(origin);
    CHECK(!motion.retarget({{(1LL << 53) + 1, 0}, {}}, {}, 0, 1));
    CHECK(!motion.retarget({{}, {1LL << 53, .25}}, {}, 0, 1));
    CHECK(motion.retarget({{1LL << 52, .0}, {}}, {}, 0, 1'000'000'000));
    const auto nearEnd = motion.sample(999'999'999);
    CHECK(nearEnd && nearEnd->position.x.tile == (1LL << 52) - 1);
    CHECK(nearEnd->position.x.fraction > .98 && nearEnd->position.x.fraction < .99);

    constexpr double largest = std::numeric_limits<double>::max();
    origin.pose = {largest, largest, 1};
    SymbolMotion turn(origin);
    const SymbolPose target{0, -largest, 0};
    CHECK(turn.retarget({}, target, INT64_MAX - 2, 2));
    const auto middle = turn.sample(INT64_MAX - 1);
    CHECK(middle && middle->pose.scale == largest / 2);
    CHECK(std::remainder(middle->pose.rotationDegrees - 180., 360.) == 0);
    CHECK(turn.sample(INT64_MAX));
    CHECK(turn.sample(INT64_MAX)->pose == target && !turn.active(INT64_MAX));

    origin.pose.scale = -1;
    SymbolMotion invalid(origin);
    CHECK(!invalid.sample(0) && !invalid.retarget({}, {}, 0, 1));
    origin.pose = {};
    origin.position.y.fraction = 1;
    CHECK(!SymbolMotion(origin).sample(0));
}
} // namespace

int main() {
    easedMotion();
    interruption();
    continuousTurn();
    rejectedCommands();
    numericalLimits();
}
