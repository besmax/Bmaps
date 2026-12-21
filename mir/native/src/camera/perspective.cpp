/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "perspective.hpp"
#include <cmath>
#include <numbers>

namespace mir {
namespace {

bool visible(double depth) noexcept {
    return depth >= 1.0 / 16 && depth <= 4;
}

} // namespace

std::optional<Perspective> Perspective::make(mir_camera_snapshot pose, int width, int height,
                                              double pitchDegrees) noexcept {
    if (width <= 0 || height <= 0 || !(pitchDegrees >= 0 && pitchDegrees <= 55)) return {};
    mir_screen_point center;
    if (mir_camera_project(&pose, pose.center, &center) != MIR_OK) return {};
    return Perspective(pose, width, height, pitchDegrees);
}

Perspective::Perspective(mir_camera_snapshot pose, int width, int height, double pitchDegrees) noexcept
    : pose_(pose), width_(width), height_(height) {
    const double pitch = pitchDegrees * (std::numbers::pi / 180);
    const double focal = height * .5 / std::tan(std::numbers::pi / 8);
    cosine_ = std::cos(pitch);
    slope_ = std::sin(pitch) / focal;
}

std::optional<mir_screen_point> Perspective::project(mir_plane_point point) const noexcept {
    mir_screen_point flat;
    if (mir_camera_project(&pose_, point, &flat) != MIR_OK) return {};
    if (slope_ == 0) return flat;
    const double depth = 1 - flat.y * slope_;
    if (!visible(depth)) return {};
    const mir_screen_point pixel{flat.x / depth, flat.y * cosine_ / depth};
    if (!std::isfinite(pixel.x) || !std::isfinite(pixel.y)) return {};
    return pixel;
}

std::optional<mir_plane_point> Perspective::ground(mir_screen_point pixel) const noexcept {
    if (!std::isfinite(pixel.x) || !std::isfinite(pixel.y)) return {};
    if (slope_ != 0) {
        const double denominator = cosine_ + pixel.y * slope_;
        if (denominator <= 0) return {};
        const double depth = cosine_ / denominator;
        if (!visible(depth)) return {};
        pixel = {pixel.x * depth, pixel.y / denominator};
    }
    mir_plane_point point;
    if (mir_camera_unproject(&pose_, pixel, &point) != MIR_OK) return {};
    return point;
}

} // namespace mir
