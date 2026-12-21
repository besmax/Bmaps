/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track.h>

#include <algorithm>
#include <cmath>
#include <limits>

namespace {

struct Bounds {
    double plane, sample;
    bool missing;
};

struct Index {
    const double* xy;
    const double* values;
    double tolerance;
    double* errors;

    Bounds build(size_t first, size_t last) const {
        if (last == first + 1)
            return {0, 0, values && std::isnan(values[first]) && std::isnan(values[last])};
        const auto middle = first + (last - first) / 2;
        const auto left = build(first, middle);
        const auto right = build(middle, last);
        const double t = double(middle - first) / double(last - first);
        const auto deviation = [=](double a, double p, double b) {
            const auto d = b - a;
            const auto v = p - a;
            if (std::isfinite(d) && std::isfinite(v)) return std::fma(-t, d, v);
            return p - std::lerp(a, b, t);
        };
        const auto dx = deviation(xy[first * 2], xy[middle * 2], xy[last * 2]);
        const auto dy = deviation(xy[first * 2 + 1], xy[middle * 2 + 1], xy[last * 2 + 1]);
        // Each child chord deviates from its parent by at most the midpoint displacement.
        const auto plane = std::hypot(dx, dy) + std::max(left.plane, right.plane);
        double sample = 0;
        const bool missing = left.missing && right.missing;
        if (values && !missing) {
            const auto a = values[first], p = values[middle], b = values[last];
            if (std::isnan(a) || std::isnan(p) || std::isnan(b))
                sample = std::numeric_limits<double>::infinity();
            else sample = std::abs(deviation(a, p, b)) + std::max(left.sample, right.sample);
        }
        errors[middle] = sample > tolerance ? -plane : plane;
        return {plane, sample, missing};
    }
};

} // namespace

extern "C" mir_status mir_track_index(const double* xy, size_t coordinates, const double* values,
        size_t value_count, double tolerance, double* errors, size_t count) {
    if (!xy || !errors || count < 2 || coordinates % 2 || coordinates / 2 != count ||
        (value_count && (!values || value_count != count)) ||
        !std::isfinite(tolerance) || tolerance < 0) return MIR_INVALID_ARGUMENT;
    for (size_t i = 0; i < coordinates; ++i) if (!std::isfinite(xy[i])) return MIR_INVALID_ARGUMENT;
    for (size_t i = 0; i < value_count; ++i) if (std::isinf(values[i])) return MIR_INVALID_ARGUMENT;
    errors[0] = errors[count - 1] = 0;
    Index{xy, value_count ? values : nullptr, tolerance, errors}.build(0, count - 1);
    return MIR_OK;
}
