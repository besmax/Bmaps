/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/camera/camera_motion.hpp>

#include "camera.hpp"

#include <algorithm>
#include <cmath>
#include <limits>

namespace mir {
namespace {

using Time = std::int64_t;
constexpr auto maximum = std::numeric_limits<Time>::max();

double seconds(Time nanos) noexcept {
    return static_cast<double>(nanos) / 1e9;
}

bool valid(const mir_camera_snapshot& frame) noexcept {
    mir_screen_point zero;
    return mir_camera_project(&frame, frame.center, &zero) == MIR_OK;
}

// Unit scale and zero rotation give checked local plane offsets in tile units.
mir_camera_snapshot localPlane(mir_plane_point center, double rotation = 0) noexcept {
    return {MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, center, 1, rotation};
}

double shortestTurn(double from, double to) noexcept {
    return std::remainder(std::remainder(to, 360.) - std::remainder(from, 360.), 360.);
}

double compatibleTangent(double distance, double tangent) noexcept {
    // A cubic arriving at rest stays monotone for starting slopes in [0, 3] times the displacement.
    return std::clamp(tangent, std::min(0., 3 * distance), std::max(0., 3 * distance));
}

std::optional<CameraPose> fittedPose(mir_plane_point low, mir_plane_point high,
                                     mir_screen_point viewport, double padding, double rotation) noexcept {
    const double width = viewport.x - 2 * padding;
    const double height = viewport.y - 2 * padding;
    if (!(padding >= 0 && width > 0 && height > 0 && std::isfinite(width) && std::isfinite(height))) return {};

    const auto plane = localPlane(low);
    mir_screen_point size;
    if (mir_camera_project(&plane, high, &size) != MIR_OK || size.x < 0 || size.y < 0 ||
        (size.x == 0 && size.y == 0)) return {};
    mir_plane_point center;
    if (mir_camera_unproject(&plane, {size.x / 2, size.y / 2}, &center) != MIR_OK) return {};

    // The greater absolute component of the two rotated diagonals spans each screen axis.
    const auto first = localPlane(low, rotation);
    const auto second = localPlane({low.tile_x, high.tile_y, low.fraction_x, high.fraction_y}, rotation);
    const mir_plane_point right{high.tile_x, low.tile_y, high.fraction_x, low.fraction_y};
    mir_screen_point a, b;
    if (mir_camera_project(&first, high, &a) != MIR_OK || mir_camera_project(&second, right, &b) != MIR_OK) return {};
    const double spanX = std::max(std::abs(a.x), std::abs(b.x));
    const double spanY = std::max(std::abs(a.y), std::abs(b.y));
    const double unbounded = std::numeric_limits<double>::infinity();
    const double scaleX = spanX > 0 ? width / spanX : unbounded;
    const double scaleY = spanY > 0 ? height / spanY : unbounded;
    return CameraPose{center, std::min(scaleX, scaleY), rotation};
}

} // namespace

CameraMotion::CameraMotion(mir_camera_snapshot initial) noexcept
    : frame_(initial), clock_(initial.timestamp_nanos) {}

std::optional<CameraMotion::Sample> CameraMotion::evaluate(Time now) const noexcept {
    if (now < clock_ || !valid(frame_)) return {};
    if (!segment_) return Sample{frame_, {}, false};

    const auto& [origin, target, duration, distance, tangent] = *segment_;
    const Time elapsed = now - origin.timestamp_nanos;
    auto frame = frame_;
    if (elapsed > 0 && now > frame.timestamp_nanos) {
        if (frame.revision == maximum) return {};
        ++frame.revision;
        frame.timestamp_nanos = now;
    }
    if (elapsed >= duration) {
        frame.center = target.center;
        frame.pixels_per_unit = target.pixelsPerUnit;
        frame.clockwise_degrees = target.clockwiseDegrees;
        return Sample{frame, {}, false};
    }

    // Hermite position and its analytic time derivative share the same fixed origin.
    const double t = static_cast<double>(elapsed) / static_cast<double>(duration);
    const double u = static_cast<double>(duration - elapsed) / static_cast<double>(duration);
    const auto offset = [=](double d, double v) { return d * t * t * (3 - 2 * t) + v * t * u * u; };
    const auto velocity = [=](double d, double v) { return u * (6 * t * d + (1 - 3 * t) * v) / seconds(duration); };
    const Delta rate{velocity(distance.x, tangent.x), velocity(distance.y, tangent.y),
                     velocity(distance.logScale, tangent.logScale), velocity(distance.degrees, tangent.degrees)};
    if (elapsed == 0) return Sample{frame, rate, true};

    // Evaluate the remaining distance directly near arrival. Subtracting two
    // large offsets would lose the final sub-tile motion on long flights.
    const bool arriving = elapsed > duration / 2;
    const auto displacement = [=](double d, double v) {
        return arriving ? u * u * (v * t - d * (3 - 2 * u)) : offset(d, v);
    };
    const auto plane = localPlane(arriving ? target.center : origin.center);
    const mir_screen_point shift{displacement(distance.x, tangent.x), displacement(distance.y, tangent.y)};
    if (mir_camera_unproject(&plane, shift, &frame.center) != MIR_OK) return {};
    if (distance.logScale != 0) {
        const double exponent = std::log2(origin.pixels_per_unit) + offset(distance.logScale, tangent.logScale);
        const auto [low, high] = std::minmax(origin.pixels_per_unit, target.pixelsPerUnit);
        frame.pixels_per_unit = exponent >= std::numeric_limits<double>::max_exponent
            ? high : std::clamp(std::exp2(exponent), low, high);
    }
    frame.clockwise_degrees = origin.clockwise_degrees + offset(distance.degrees, tangent.degrees);
    if (!valid(frame)) return {};
    return Sample{frame, rate, true};
}

std::optional<mir_camera_snapshot> CameraMotion::sample(Time now) noexcept {
    const auto current = evaluate(now);
    if (!current) return {};
    frame_ = current->frame;
    clock_ = now;
    if (!current->moving) segment_.reset();
    return frame_;
}

bool CameraMotion::begin(const Sample& current, CameraPose target, Time now, Time duration, Mode mode) noexcept {
    auto origin = current.frame;
    if (duration <= 0 || duration > maximum - now || origin.revision == maximum ||
        !(target.pixelsPerUnit > 0) || !std::isfinite(target.pixelsPerUnit) ||
        !std::isfinite(target.clockwiseDegrees)) return false;

    const auto plane = localPlane(origin.center);
    mir_screen_point shift;
    if (mir_camera_project(&plane, target.center, &shift) != MIR_OK) return false;
    const Delta distance{shift.x, shift.y, std::log2(target.pixelsPerUnit) - std::log2(origin.pixels_per_unit),
                         shortestTurn(origin.clockwise_degrees, target.clockwiseDegrees)};
    const auto slope = [=](double d, double rate) {
        return mode == Mode::Inertia ? 2 * d : compatibleTangent(d, rate * seconds(duration));
    };
    const Delta tangent{slope(distance.x, current.velocity.x), slope(distance.y, current.velocity.y),
                        slope(distance.logScale, current.velocity.logScale),
                        slope(distance.degrees, current.velocity.degrees)};

    origin.timestamp_nanos = now;
    frame_ = current.frame;
    clock_ = now;
    segment_ = Segment{origin, target, duration, distance, tangent};
    following_ = mode == Mode::Follow;
    return true;
}

bool CameraMotion::flyTo(CameraPose target, Time now, Time duration) noexcept {
    const auto current = evaluate(now);
    return current && begin(*current, target, now, duration, Mode::Flight);
}

bool CameraMotion::fit(mir_plane_point low, mir_plane_point high, mir_screen_point viewport,
                       double padding, Time now, Time duration) noexcept {
    const auto current = evaluate(now);
    if (!current) return false;
    const auto target = fittedPose(low, high, viewport, padding, current->frame.clockwise_degrees);
    return target && begin(*current, *target, now, duration, Mode::Flight);
}

bool CameraMotion::inertia(mir_screen_point velocity, Time now, Time duration) noexcept {
    const auto current = evaluate(now);
    if (!current || duration <= 0) return false;
    const auto& frame = current->frame;
    const double integral = -seconds(duration) / 2;
    mir_plane_point stop;
    if (mir_camera_unproject(&frame, {velocity.x * integral, velocity.y * integral}, &stop) != MIR_OK) return false;
    return begin(*current, {stop, frame.pixels_per_unit, frame.clockwise_degrees}, now, duration, Mode::Inertia);
}

bool CameraMotion::follow(mir_plane_point location, Time now, Time duration) noexcept {
    const auto current = evaluate(now);
    if (!current) return false;
    const auto& frame = current->frame;
    return begin(*current, {location, frame.pixels_per_unit, frame.clockwise_degrees}, now, duration, Mode::Follow);
}

bool CameraMotion::updateLocation(mir_plane_point location, Time now, Time duration) noexcept {
    return following_ && follow(location, now, duration);
}

bool CameraMotion::takeOver(Time now) noexcept {
    if (!sample(now)) return false;
    segment_.reset();
    following_ = false;
    return true;
}

bool CameraMotion::gesture(const mir_camera_command& command, Time now) noexcept {
    if (command.kind != MIR_CAMERA_PAN && command.kind != MIR_CAMERA_PINCH && command.kind != MIR_CAMERA_ROTATE)
        return false;
    const auto current = evaluate(now);
    if (!current || frame_.revision == maximum) return false;
    auto next = current->frame;
    if (!applyCameraCommand(next, command)) return false;
    next.timestamp_nanos = now;
    next.revision = frame_.revision + 1;
    frame_ = next;
    clock_ = now;
    segment_.reset();
    following_ = false;
    return true;
}

} // namespace mir
