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

constexpr double nearDepth = 1.0 / 16;
constexpr double farDepth = 4;

bool visible(double depth) noexcept {
    return depth >= nearDepth && depth <= farDepth;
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
    : pose_(pose), width_(width), height_(height), pitch_(pitchDegrees) {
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

std::optional<mir_screen_point> Perspective::flatOffset(mir_screen_point pixel) const noexcept {
    if (!std::isfinite(pixel.x) || !std::isfinite(pixel.y)) return {};
    if (slope_ != 0) {
        const double denominator = cosine_ + pixel.y * slope_;
        if (denominator <= 0) return {};
        const double depth = cosine_ / denominator;
        if (!visible(depth)) return {};
        pixel = {pixel.x * depth, pixel.y / denominator};
    }
    if (!std::isfinite(pixel.x) || !std::isfinite(pixel.y)) return {};
    return pixel;
}

std::optional<mir_plane_point> Perspective::ground(mir_screen_point pixel) const noexcept {
    const auto flat = flatOffset(pixel);
    mir_plane_point point;
    if (!flat || mir_camera_unproject(&pose_, *flat, &point) != MIR_OK) return {};
    return point;
}

std::optional<double> Perspective::maxScale(mir_screen_point pixel) const noexcept {
    if (!ground(pixel)) return {};
    if (slope_ == 0) return pose_.pixels_per_unit;
    // The largest singular value of the local projection derivative gives
    // the most stretched ground direction. Bearing is an orthogonal factor.
    const double a = (cosine_ + pixel.y * slope_) / cosine_;
    const double b = a * pixel.x * slope_;
    const double c = cosine_ * a * a;
    const double stretch = .5 * (std::hypot(a+c, b) + std::hypot(a-c, b));
    const double scale = pose_.pixels_per_unit * stretch;
    if (!std::isfinite(scale) || scale <= 0) return {};
    return scale;
}

std::array<float, 16> Perspective::clipTransform(bool homogeneousDepth) const noexcept {
    const double k = height_ * .5 * slope_;
    // w = 1 + k*y. Map the same eye-depth interval used for ground hits
    // into the backend's clip range before hardware perspective division.
    const double low = homogeneousDepth ? -1.0 : 0.0;
    const double scale = (farDepth - low * nearDepth) / (farDepth - nearDepth);
    const double bias = (low - scale) * nearDepth;
    const double vertical = -cosine_ * std::tan(std::numbers::pi / 8);
    return {1, 0, 0, 0,
            0, float(cosine_), float(k * scale), float(k),
            0, float(std::sin(pitch_ * std::numbers::pi / 180)), float(vertical * scale), float(vertical),
            0, 0, float(scale + bias), 1};
}

std::optional<Perspective> Perspective::changed(std::span<const PlaneGesture> changes,
                                                 int64_t timestampNanos) const noexcept {
    if (changes.empty() || timestampNanos < 0 || pose_.revision == INT64_MAX) return {};
    auto current = *this;
    for (const auto& change : changes) {
        const auto fixed = current.ground(change.from);
        if (!fixed) return {};
        auto pose = current.pose_;
        pose.center = *fixed;
        pose.pixels_per_unit *= change.multiplier;
        pose.clockwise_degrees += change.clockwiseDegrees;
        auto next = make(pose, width_, height_, current.pitch_ + change.pitchDegrees);
        if (!next) return {};
        // Negate the ground displacement after the perspective divide.
        const auto offset = next->flatOffset(change.to);
        if (!offset || mir_camera_unproject(&pose, {-offset->x, -offset->y}, &next->pose_.center) != MIR_OK)
            return {};
        // A signed tile delta can fit in one direction only at INT64_MIN.
        if (!next->project(*fixed) || !next->ground(change.to)) return {};
        current = *next;
    }
    ++current.pose_.revision;
    current.pose_.timestamp_nanos = timestampNanos;
    return current;
}

std::optional<mir_plane_point> PerspectiveFrame::pick(FrameKey displayed, mir_screen_point pixel) const noexcept {
    if (!key.generation || !key.revision || key != displayed ||
        pixel.x < -view.width() * .5 || pixel.x >= view.width() * .5 ||
        pixel.y < -view.height() * .5 || pixel.y >= view.height() * .5) return {};
    return view.ground(pixel);
}

} // namespace mir
