/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>
#include <mir/core/frame_key.hpp>
#include <array>
#include <optional>
#include <span>

namespace mir {

/// One simultaneous input sample, with center-relative centroids in physical
/// pixels, a positive scale ratio and additive changes in degrees.
struct PlaneGesture {
    mir_screen_point from, to;
    double multiplier, clockwiseDegrees, pitchDegrees;
};

/// Experimental pinhole view of z=0. All pixels are relative to the viewport
/// center, right and down positive. Depth is relative to the target distance.
class Perspective {
public:
    /// Build a 45 degree vertical field of view. Lab pitch is 0..55 degrees
    /// from nadir. Positive pitch makes the upper edge more distant.
    static std::optional<Perspective> make(mir_camera_snapshot pose, int width, int height,
                                           double pitchDegrees) noexcept;

    /// Project a point inside the depth interval, including offscreen positions.
    std::optional<mir_screen_point> project(mir_plane_point point) const noexcept;
    /// Intersect a ray with the plane. Reject missing or unrepresentable hits.
    std::optional<mir_plane_point> ground(mir_screen_point pixel) const noexcept;

    /// Maximum local pixels per tile at a ground hit. Divide by the source
    /// tile edge in texels to estimate magnification for square texels.
    std::optional<double> maxScale(mir_screen_point pixel) const noexcept;

    /// Column-major matrix from normalized device coordinates (Y up,
    /// elevation in half-viewport heights toward the eye at zero tilt)
    /// to clip space. Homogeneous depth selects [-w,w] instead of [0,w].
    std::array<float, 16> clipTransform(bool homogeneousDepth) const noexcept;

    /// Return a new snapshot only if every anchor and pose is representable.
    std::optional<Perspective> changed(std::span<const PlaneGesture> changes,
                                       int64_t timestampNanos) const noexcept;
    const mir_camera_snapshot& pose() const noexcept { return pose_; }
    double pitch() const noexcept { return pitch_; }
    int width() const noexcept { return width_; }
    int height() const noexcept { return height_; }

private:
    std::optional<mir_screen_point> flatOffset(mir_screen_point pixel) const noexcept;
    Perspective(mir_camera_snapshot pose, int width, int height, double pitchDegrees) noexcept;

    mir_camera_snapshot pose_;
    int width_, height_;
    double pitch_, cosine_, slope_;
};

/// Bind one immutable view to its submission. The host supplies the displayed
/// frame key for the same owner, retiring its generation on surface resize.
struct PerspectiveFrame {
    FrameKey key;
    Perspective view;

    /// Reject mismatched keys and points outside the half-open viewport.
    std::optional<mir_plane_point> pick(FrameKey displayed, mir_screen_point pixel) const noexcept;
};

} // namespace mir
