/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/symbols.hpp>

#include <cmath>
#include <cstdint>
#include <limits>
#include <optional>

namespace mir {

/// Interruptible interpolation of a single symbol’s plane position and pose using caller-supplied
/// monotonic nanoseconds. Sampling returns a value independent of the stored target.
class SymbolMotion {
public:
    explicit SymbolMotion(Symbol initial) noexcept : origin_(initial), target_(initial) {
        if (!valid(initial.pose) || !PlaneTransform{initial.position, 1}.project(initial.position))
            origin_.reset();
    }

    /// Commands use monotonic nanoseconds. A zero duration applies the target immediately.
    [[nodiscard]] bool retarget(PlanePoint position, SymbolPose pose, std::int64_t now,
                                std::int64_t duration) noexcept {
        if (now < start_ || duration < 0 || duration > std::numeric_limits<std::int64_t>::max() - now ||
            !valid(pose)) return false;
        const auto current = sample(now);
        if (!current) return false;
        const auto distance = PlaneTransform{current->position, 1}.project(position);
        if (!distance) return false;

        origin_ = current;
        target_.position = position;
        target_.pose = pose;
        distance_ = *distance;
        // Reduce both endpoints before subtraction so even opposite finite extremes are safe.
        angle_ = std::remainder(current->pose.rotationDegrees, 360.);
        turn_ = std::remainder(std::remainder(pose.rotationDegrees, 360.) - angle_, 360.);
        start_ = now;
        duration_ = *current == target_ ? 0 : duration;
        return true;
    }

    [[nodiscard]] bool active(std::int64_t now) const noexcept {
        return now >= start_ && now - start_ < duration_;
    }

    [[nodiscard]] std::optional<Symbol> sample(std::int64_t now) const noexcept {
        if (!origin_ || now < start_) return {};
        if (!active(now)) return target_;
        if (now == start_) return origin_;

        // Evaluate smoothstep from the nearer endpoint to retain sub-tile motion on long paths.
        const auto elapsed = now - start_;
        const bool arriving = elapsed > duration_ / 2;
        const auto& from = arriving ? target_ : *origin_;
        const auto& to = arriving ? *origin_ : target_;
        const double t = static_cast<double>(arriving ? duration_ - elapsed : elapsed) /
                         static_cast<double>(duration_);
        const double weight = t * t * (3 - 2 * t);
        const double offset = arriving ? -weight : weight;
        const auto position = PlaneTransform{from.position, 1}.unproject(
            {distance_.x * offset, distance_.y * offset});
        if (!position) return {};

        Symbol result = from;
        result.position = *position;
        result.pose.scale = std::lerp(from.pose.scale, to.pose.scale, weight);
        result.pose.alpha = std::lerp(from.pose.alpha, to.pose.alpha, weight);
        if (from.pose.rotationDegrees != to.pose.rotationDegrees)
            result.pose.rotationDegrees = angle_ + turn_ * (arriving ? 1 - weight : weight);
        return result;
    }

private:
    static bool valid(SymbolPose pose) noexcept {
        return std::isfinite(pose.scale) && pose.scale >= 0 &&
            std::isfinite(pose.rotationDegrees) && pose.alpha >= 0 && pose.alpha <= 1;
    }

    std::optional<Symbol> origin_;
    Symbol target_;
    LocalPoint distance_;
    double angle_{}, turn_{};
    std::int64_t start_{}, duration_{};
};

} // namespace mir
