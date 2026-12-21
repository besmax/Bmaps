/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>
#include <optional>

namespace mir {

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

private:
    Perspective(mir_camera_snapshot pose, int width, int height, double pitchDegrees) noexcept;

    mir_camera_snapshot pose_;
    int width_, height_;
    double cosine_, slope_;
};

} // namespace mir
