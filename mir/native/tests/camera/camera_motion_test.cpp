/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/camera/camera_motion.hpp>

#undef NDEBUG
#include <cassert>
#include <cmath>
#include <cstdint>
#include <initializer_list>
#include <limits>

namespace {

using mir::CameraMotion;
using mir::CameraPose;
using I = std::int64_t;
constexpr I tile = I{1} << 60;
constexpr I start = (I{1} << 60) + 37;
constexpr I second = 1'000'000'000;
constexpr I half = start + second / 2;
constexpr I end = start + second;
constexpr I step = 10'000;
constexpr I limit = std::numeric_limits<I>::max();
constexpr mir_camera_snapshot initial{
    MIR_CAMERA_SNAPSHOT_VERSION, 0, 7, start, {tile, -tile, .75, .25}, 128, 350
};
constexpr CameraPose destination{{tile + 4, -tile - 2, .75, .25}, 512, 10};
constexpr CameraPose further{{tile + 8, -tile - 4, .75, .25}, 1024, 30};

void near(double actual, double expected, double tolerance = 1e-10) {
    assert(std::abs(actual - expected) <= tolerance);
}

double x(const mir_camera_snapshot& frame) {
    return static_cast<double>(frame.center.tile_x - tile) + frame.center.fraction_x - .75;
}

double y(const mir_camera_snapshot& frame) {
    return static_cast<double>(frame.center.tile_y + tile) + frame.center.fraction_y - .25;
}

mir_camera_snapshot at(CameraMotion& motion, I time) {
    const auto frame = motion.sample(time);
    assert(frame && frame->version == MIR_CAMERA_SNAPSHOT_VERSION && frame->reserved == 0);
    assert(frame->center.fraction_x >= 0 && frame->center.fraction_x < 1);
    assert(frame->center.fraction_y >= 0 && frame->center.fraction_y < 1);
    return *frame;
}

void exact(const mir_camera_snapshot& frame, CameraPose goal) {
    assert(frame.center.tile_x == goal.center.tile_x && frame.center.tile_y == goal.center.tile_y);
    assert(frame.center.fraction_x == goal.center.fraction_x && frame.center.fraction_y == goal.center.fraction_y);
    assert(frame.pixels_per_unit == goal.pixelsPerUnit && frame.clockwise_degrees == goal.clockwiseDegrees);
}

void flight() {
    CameraMotion motion(initial);
    assert(motion.flyTo(destination, start, second));
    assert(motion.active() && !motion.following());
    assert(at(motion, start).revision == 7);
    const auto quarter = at(motion, start + second / 4);
    assert(quarter.revision == 8 && quarter.timestamp_nanos == start + second / 4);
    near(x(quarter), .625);
    near(y(quarter), -.3125);
    near(std::log2(quarter.pixels_per_unit), 7.3125);
    near(std::remainder(quarter.clockwise_degrees, 360.), -6.875);
    const auto mid = at(motion, half);
    near(x(mid), 2);
    near(y(mid), -1);
    near(mid.pixels_per_unit, 256);
    near(std::remainder(mid.clockwise_degrees, 360.), 0);
    assert(at(motion, half).revision == mid.revision);
    exact(at(motion, end), destination);
    assert(!motion.active());
    assert(at(motion, end + second).revision == mid.revision + 1);
    assert(!motion.sample(end));
}

void retarget() {
    CameraMotion motion(initial);
    assert(motion.flyTo(destination, start, second));
    const auto before = at(motion, half - step);
    assert(motion.flyTo(further, half, second));
    const auto mid = at(motion, half);
    const auto after = at(motion, half + step);
    near(x(mid), 2);
    near(y(mid), -1);
    for (const auto& frame : {before, after}) {
        const double seconds = static_cast<double>(frame.timestamp_nanos - half) / second;
        near((x(frame) - x(mid)) / seconds, 6, .001);
        near((y(frame) - y(mid)) / seconds, -3, .001);
        near(std::log2(frame.pixels_per_unit / mid.pixels_per_unit) / seconds, 3, .001);
        near(std::remainder(frame.clockwise_degrees - mid.clockwise_degrees, 360.) / seconds, 30, .001);
    }
    exact(at(motion, half + second), further);

    CameraMotion reverse(initial);
    assert(reverse.flyTo(destination, start, second));
    assert(reverse.flyTo({initial.center, 128, 350}, half, second));
    assert(x(at(reverse, half + step)) < 2);
    near(x(at(reverse, end)), 1);
}

void fitRotatedBounds() {
    auto seed = initial;
    seed.clockwise_degrees = 30;
    CameraMotion motion(seed);
    constexpr mir_plane_point low{tile, -tile, .875, .125};
    constexpr mir_plane_point high{tile + 4, -tile + 2, .875, .125};
    assert(motion.fit(low, high, {900, 500}, 40, start, second));
    near(x(at(motion, half)), 1.0625);
    const auto frame = at(motion, end);
    near(x(frame), 2.125);
    near(y(frame), .875);
    near(frame.clockwise_degrees, 30);
    near(frame.pixels_per_unit, 420 / (2 + std::sqrt(3.)));
    for (auto tx : {low.tile_x, high.tile_x}) {
        for (auto ty : {low.tile_y, high.tile_y}) {
            mir_screen_point pixel{};
            assert(mir_camera_project(&frame, {tx, ty, .875, .125}, &pixel) == MIR_OK);
            assert(std::abs(pixel.x) <= 410 + 1e-9 && std::abs(pixel.y) <= 210 + 1e-9);
        }
    }
    seed.clockwise_degrees = 90;
    CameraMotion portrait(seed);
    assert(portrait.fit(low, high, {240, 800}, 20, start, second));
    near(at(portrait, end).pixels_per_unit, 100);
}

void followAndTakeOver() {
    CameraMotion motion(initial);
    assert(!motion.updateLocation(destination.center, start, second));
    assert(motion.follow(destination.center, start, second));
    assert(motion.following());
    assert(motion.updateLocation(further.center, half, second));
    near(x(at(motion, half + step)), 2.00006, 1e-9);
    exact(at(motion, half + second), {further.center, 128, 350});
    assert(motion.following() && !motion.active());
    assert(motion.updateLocation(initial.center, end + second, second));
    assert(motion.takeOver(end + second + second / 2));
    assert(!motion.following() && !motion.active());
    assert(!motion.updateLocation(destination.center, end + 2 * second, second));
    near(x(at(motion, end + 3 * second)), 4);

    CameraMotion flight(initial);
    assert(flight.flyTo(destination, start, second));
    mir_camera_command pan{};
    pan.kind = MIR_CAMERA_PAN;
    pan.x = 64;
    pan.y = -128;
    assert(flight.gesture(pan, half));
    assert(!flight.active());
    const auto moved = at(flight, end);
    near(x(moved), 1.75);
    near(y(moved), -.5);
    near(moved.pixels_per_unit, 256);
    assert(moved.timestamp_nanos == half && moved.revision == initial.revision + 1);
}

void inertia() {
    auto seed = initial;
    seed.clockwise_degrees = 90;
    CameraMotion motion(seed);
    assert(motion.inertia({512, -256}, start, second));
    const auto mid = at(motion, half);
    near(x(mid), .75);
    near(y(mid), 1.5);
    assert(mid.pixels_per_unit == 128 && mid.clockwise_degrees == 90);
    near(x(at(motion, end - step)), 1, 2e-10);
    near(y(at(motion, end)), 2);
    assert(!motion.active());

    CameraMotion interrupted(seed);
    assert(interrupted.inertia({512, -256}, start, second));
    assert(interrupted.takeOver(half));
    near(y(at(interrupted, end)), 1.5);
    assert(!interrupted.active());
}

void timestampLimits() {
    auto seed = initial;
    seed.timestamp_nanos = std::numeric_limits<I>::min();
    CameraMotion invalid(seed);
    assert(!invalid.flyTo(destination, seed.timestamp_nanos, 1));
    assert(!invalid.sample(limit));

    CameraMotion motion(initial);
    assert(!motion.flyTo(destination, limit, 1));
    assert(motion.flyTo(destination, limit - second, second));
    exact(at(motion, limit), destination);
}

void rejectAtomically() {
    CameraMotion motion(initial);
    assert(motion.flyTo(destination, start, second));
    at(motion, half);
    assert(!motion.sample(half - 1));
    assert(!motion.takeOver(start));
    assert(!motion.flyTo(further, end, 0));
    assert(!motion.flyTo(further, end, limit));
    assert(!motion.flyTo({{}, NAN, 0}, end, second));
    assert(!motion.flyTo({initial.center, 1, INFINITY}, end, second));
    assert(!motion.follow({0, 0, 1, 0}, end, second));
    assert(!motion.inertia({NAN, 1}, end, second));
    assert(!motion.fit(initial.center, initial.center, {100, 100}, 0, end, second));
    assert(!motion.fit(initial.center, {tile + 2, -tile + 2, 0, 0}, {100, 100}, 50, end, second));
    mir_camera_command pinch{};
    pinch.kind = MIR_CAMERA_PINCH;
    pinch.multiplier = -1;
    assert(!motion.gesture(pinch, end));
    assert(motion.active() && !motion.following());
    near(x(at(motion, half)), 2);
    exact(at(motion, end), destination);

    auto invalid = initial;
    ++invalid.version;
    assert(!CameraMotion(invalid).sample(start));
    auto edge = initial;
    edge.center.tile_x = limit;
    edge.clockwise_degrees = 0;
    assert(!CameraMotion(edge).inertia({-512, 0}, start, second));
    assert(!CameraMotion(edge).flyTo({{-2, -tile, 0, 0}, 1, 0}, start, second));
    edge.revision = limit;
    assert(!CameraMotion(edge).flyTo({edge.center, 2, 0}, start, second));
}

} // namespace

int main() {
    for (bool ascending : {false, true}) {
        auto frame = initial;
        const double maximumScale = std::numeric_limits<double>::max();
        if (!ascending) frame.pixels_per_unit = maximumScale;
        const double target = ascending ? maximumScale : initial.pixels_per_unit;
        CameraMotion motion(frame);
        assert(motion.flyTo({frame.center, target, 0}, start, second));
        double last = frame.pixels_per_unit;
        for (I time : {start + 1, half, end - 1, end}) {
            const auto pose = motion.sample(time);
            assert(pose && std::isfinite(pose->pixels_per_unit));
            assert(ascending ? pose->pixels_per_unit >= last : pose->pixels_per_unit <= last);
            last = pose->pixels_per_unit;
        }
        assert(last == target);
    }

    flight();
    retarget();
    fitRotatedBounds();
    followAndTakeOver();
    inertia();
    timestampLimits();
    rejectAtomically();
}
