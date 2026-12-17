/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "camera.hpp"
#include <mir/camera/plane.hpp>

#include <cmath>
#include <numbers>

namespace {

mir::PlanePoint planePoint(mir_plane_point p) {
    return {{p.tile_x, p.fraction_x}, {p.tile_y, p.fraction_y}};
}

mir_plane_point abiPoint(mir::PlanePoint p) {
    return {p.x.tile, p.y.tile, p.x.fraction, p.y.fraction};
}

bool valid(const mir_camera_snapshot& s) {
    return s.version == MIR_CAMERA_SNAPSHOT_VERSION && s.reserved == 0 &&
           s.center.fraction_x >= 0 && s.center.fraction_x < 1 &&
           s.center.fraction_y >= 0 && s.center.fraction_y < 1 &&
           std::isfinite(s.pixels_per_unit) && s.pixels_per_unit > 0 &&
           std::isfinite(s.clockwise_degrees) && s.timestamp_nanos >= 0 && s.revision >= 0;
}

mir::LocalPoint rotate(mir::LocalPoint p, double degrees) {
    // Reduce in degrees so quarter turns stay exact, even for large angles.
    int quadrant;
    const double radians = std::remquo(degrees, 90.0, &quadrant) * (std::numbers::pi / 180);
    const double c = std::cos(radians), s = std::sin(radians);
    const double x = p.x * c - p.y * s;
    const double y = p.x * s + p.y * c;
    switch ((quadrant % 4 + 4) % 4) {
        case 1: return {-y, x};
        case 2: return {-x, -y};
        case 3: return {y, -x};
        default: return {x, y};
    }
}

std::optional<mir::PlanePoint> offset(mir_plane_point origin, const mir_camera_snapshot& frame,
                                      mir::LocalPoint pixels) {
    const mir::PlaneTransform plane{planePoint(origin), frame.pixels_per_unit};
    return plane.unproject(rotate(pixels, -frame.clockwise_degrees));
}

bool changeAtAnchor(mir_camera_snapshot& next, const mir_camera_command& command) {
    const mir::LocalPoint anchor{command.x, command.y};
    const auto fixed = offset(next.center, next, anchor);
    if (!fixed) return false;

    if (command.kind == MIR_CAMERA_PINCH) next.pixels_per_unit *= command.multiplier;
    else next.clockwise_degrees += command.clockwise_degrees;
    if (!valid(next)) return false;

    const auto center = offset(abiPoint(*fixed), next, {-anchor.x, -anchor.y});
    if (!center) return false;
    next.center = abiPoint(*center);
    return true;
}

} // namespace

bool mir::applyCameraCommand(mir_camera_snapshot& next, const mir_camera_command& command) noexcept {
    if (command.reserved != 0) return false;
    switch (command.kind) {
        case MIR_CAMERA_SET:
            next.center = command.center;
            next.pixels_per_unit = command.pixels_per_unit;
            next.clockwise_degrees = command.clockwise_degrees;
            return valid(next);
        case MIR_CAMERA_PAN: {
            const auto center = offset(next.center, next, {-command.x, -command.y});
            if (!center) return false;
            next.center = abiPoint(*center);
            return true;
        }
        case MIR_CAMERA_PINCH:
        case MIR_CAMERA_ROTATE:
            return changeAtAnchor(next, command);
        default: return false;
    }
}

mir_status mir_camera_project(const mir_camera_snapshot* frame, mir_plane_point point, mir_screen_point* out) {
    if (!frame || !out || !valid(*frame)) return MIR_INVALID_ARGUMENT;
    const mir::PlaneTransform plane{planePoint(frame->center), frame->pixels_per_unit};
    const auto local = plane.project(planePoint(point));
    if (!local) return MIR_INVALID_ARGUMENT;
    const auto screen = rotate(*local, frame->clockwise_degrees);
    if (!std::isfinite(screen.x) || !std::isfinite(screen.y)) return MIR_INVALID_ARGUMENT;
    *out = {screen.x, screen.y};
    return MIR_OK;
}

mir_status mir_camera_unproject(const mir_camera_snapshot* frame, mir_screen_point pixels, mir_plane_point* out) {
    if (!frame || !out || !valid(*frame)) return MIR_INVALID_ARGUMENT;
    const auto point = offset(frame->center, *frame, {pixels.x, pixels.y});
    if (!point) return MIR_INVALID_ARGUMENT;
    *out = abiPoint(*point);
    return MIR_OK;
}
