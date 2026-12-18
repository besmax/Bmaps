/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>

#include <cstdint>
#include <optional>

namespace mir {

/// Camera destination in split plane coordinates, physical pixels per unit and clockwise degrees.
struct CameraPose {
    mir_plane_point center;
    double pixelsPerUnit;
    double clockwiseDegrees;
};

/// Use one monotonic nanosecond clock for commands and samples. Durations must
/// be positive. Failed calls leave the trajectory and clock unchanged.
class CameraMotion {
public:
    explicit CameraMotion(mir_camera_snapshot initial) noexcept;

    [[nodiscard]] std::optional<mir_camera_snapshot> sample(std::int64_t now) noexcept;
    [[nodiscard]] bool active() const noexcept { return segment_.has_value(); }
    [[nodiscard]] bool following() const noexcept { return following_; }

    /// Fly along the shortest turn with logarithmic zoom. Each component keeps
    /// its incoming velocity up to the largest slope that avoids overshoot.
    [[nodiscard]] bool flyTo(CameraPose target, std::int64_t now, std::int64_t duration) noexcept;
    /// Fit ordered plane bounds at the current rotation. Viewport and uniform padding are in pixels.
    [[nodiscard]] bool fit(mir_plane_point low, mir_plane_point high, mir_screen_point viewport,
                           double padding, std::int64_t now, std::int64_t duration) noexcept;
    /// Content velocity in screen pixels per second, decelerating uniformly to rest.
    [[nodiscard]] bool inertia(mir_screen_point velocity, std::int64_t now, std::int64_t duration) noexcept;

    /// Follow retains zoom and heading. Only an explicit follow can re-enable location updates.
    [[nodiscard]] bool follow(mir_plane_point location, std::int64_t now, std::int64_t duration) noexcept;
    [[nodiscard]] bool updateLocation(mir_plane_point location, std::int64_t now, std::int64_t duration) noexcept;
    [[nodiscard]] bool takeOver(std::int64_t now) noexcept;
    [[nodiscard]] bool gesture(const mir_camera_command& command, std::int64_t now) noexcept;

private:
    struct Delta {
        double x{}, y{}, logScale{}, degrees{};
    };
    struct Segment {
        mir_camera_snapshot origin;
        CameraPose target;
        std::int64_t duration;
        Delta distance, tangent;
    };
    struct Sample {
        mir_camera_snapshot frame;
        Delta velocity;
        bool moving;
    };
    enum class Mode { Flight, Follow, Inertia };

    [[nodiscard]] std::optional<Sample> evaluate(std::int64_t now) const noexcept;
    bool begin(const Sample& current, CameraPose target, std::int64_t now,
               std::int64_t duration, Mode mode) noexcept;

    mir_camera_snapshot frame_;
    std::int64_t clock_;
    std::optional<Segment> segment_;
    bool following_{};
};

} // namespace mir
