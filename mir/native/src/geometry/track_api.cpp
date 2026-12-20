/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track.h>
#include <mir/geometry/track_gradient.hpp>

#include <cmath>
#include <new>
#include <vector>

namespace {

std::optional<mir::MeasuredTrack> measure(std::span<const double> xy, std::span<const int32_t> runs) {
    if (runs.empty() || runs.front() != 0 || xy.size() % 2 || runs.size() > xy.size() / 4) return {};
    mir::TrackBlocks blocks;
    for (std::size_t i = 0; i < runs.size(); ++i) {
        const auto start = std::size_t(runs[i]);
        const auto end = i + 1 == runs.size() ? xy.size() / 2 : std::size_t(runs[i + 1]);
        if (end > xy.size() / 2 || start >= end || end - start < 2) return {};
        for (auto v = start; v < end; ++v) {
            const auto x = xy[2 * v], y = xy[2 * v + 1];
            if (!(x >= -0x1p63 && x < 0x1p63 && y >= -0x1p63 && y < 0x1p63)) return {};
            if (!blocks.append({mir::track_detail::split(x), mir::track_detail::split(y)}, v == start)) return {};
        }
    }
    return mir::MeasuredTrack::prepare(blocks.snapshot());
}

} // namespace

extern "C" mir_status mir_track_render(const double* xy, size_t coordinates, const int32_t* runs,
        size_t run_count, const double* values, size_t value_count, const double* stops, size_t stop_elements,
        int32_t color, double scale, double angle, double stroke, int32_t width, int32_t height,
        uint8_t* rgba, size_t bytes) try {
    if (!xy || !runs || !rgba || (value_count && !values) || (stop_elements && !stops) ||
        width <= 0 || height <= 0 || std::uint64_t(width) * height * 4 != bytes ||
        !(scale > 0 && stroke > 0) || !std::isfinite(scale) || !std::isfinite(angle) ||
        !std::isfinite(stroke) || stop_elements % 2) return MIR_INVALID_ARGUMENT;
    const auto path = measure({xy, coordinates}, {runs, run_count});
    if (!path) return MIR_INVALID_ARGUMENT;
    const mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, scale, angle};
    const mir::TrackTarget target{std::uint32_t(width), std::uint32_t(height), {rgba, bytes}};
    if (!value_count && !stop_elements) {
        return mir::rasterTrack(*path, camera, stroke, color, target) ? MIR_OK : MIR_DRIVER_FAILURE;
    }
    std::vector<mir::TrackStop> ramp;
    for (std::size_t i = 0; i < stop_elements; i += 2) {
        const auto argb = stops[i + 1];
        if (!(argb >= INT32_MIN && argb <= INT32_MAX && std::trunc(argb) == argb)) return MIR_INVALID_ARGUMENT;
        ramp.push_back({stops[i], std::uint32_t(std::int32_t(argb))});
    }
    const auto sampling = value_count == coordinates / 2 ? mir::TrackSampling::vertices : mir::TrackSampling::edges;
    const mir::TrackGradient paint{ramp, {values, value_count}, sampling, std::uint32_t(color)};
    if (!mir::track_detail::validGradient(paint, path->snapshot())) return MIR_INVALID_ARGUMENT;
    return mir::rasterTrack(*path, camera, stroke, paint, target) ? MIR_OK : MIR_DRIVER_FAILURE;
} catch (const std::bad_alloc&) {
    return MIR_OUT_OF_MEMORY;
} catch (...) {
    return MIR_DRIVER_FAILURE;
}
