/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/symbol_motion.hpp>

#include <algorithm>
#include <array>
#include <numbers>

namespace mir {

struct SceneTiming {
    std::int64_t duration{}; // Nanoseconds on the caller's monotonic clock.
    double pulse{};          // Fractional scale increase at the midpoint of one pulse.
    bool springScale{};
    bool reducedMotion{};
};

struct SceneImage {
    SymbolArtwork artwork{};
    double weight{};
    bool operator==(const SceneImage&) const = default;
};

struct SceneSample {
    Symbol symbol;
    double reveal{1};
    std::array<SceneImage, 4> images{};
    std::size_t imageCount{1};
    bool operator==(const SceneSample&) const = default;

    // Convert premultiplied mixture weights to back-to-front source-over opacities.
    template<class Emit>
    bool draw(Emit&& emit) const {
        if (!imageCount || imageCount > images.size()) return false;
        if (imageCount == 1) return emit(symbol);
        double residual = 1 - symbol.pose.alpha;
        for (std::size_t i = 0; i < imageCount; ++i) {
            Symbol part = symbol;
            part.artwork = images[i].artwork;
            const double contribution = symbol.pose.alpha * images[i].weight;
            residual += contribution;
            part.pose.alpha = residual > 0 ? contribution / residual : 0;
            if (!emit(part)) return false;
        }
        return true;
    }
};

/// One owner, no timers. Retargeting samples all channels before committing a new command.
class SceneMotion {
public:
    explicit SceneMotion(Symbol symbol, double reveal = 1)
        : pose_(symbol), from_(single(symbol, reveal)), target_(symbol), reveal_(reveal) {}

    [[nodiscard]] bool active(std::int64_t now) const {
        return now >= start_ && now - start_ < timing_.duration;
    }

    [[nodiscard]] bool retarget(Symbol target, double reveal, std::int64_t now, SceneTiming timing) {
        if (target.id != target_.id || target.z != target_.z || !unit(reveal) ||
            !(timing.pulse >= 0 && std::isfinite(timing.pulse))) return false;
        auto current = at(now);
        if (!current) return false;
        SymbolMotion pose(current->symbol);
        if (!pose.retarget(target.position, target.pose, now, timing.duration)) return false;
        if (timing.reducedMotion || (!pose.active(now) && current->imageCount == 1 &&
            current->images[0].artwork == target.artwork && reveal == current->reveal &&
            (timing.pulse == 0 || target.pose.scale == 0))) timing.duration = 0;

        if (timing.duration > 0) {
            // Keep interruption storage bounded. A rejected fifth distinct image leaves the blend running.
            if (current->imageCount == current->images.size() &&
                std::none_of(current->images.begin(), current->images.end(),
                    [&](auto image) { return image.artwork == target.artwork; })) return false;
            const double peak = std::max(current->symbol.pose.scale, target.pose.scale);
            if (!std::isfinite(peak * (timing.springScale ? 2 : 1) * (1 + timing.pulse))) return false;
        }
        pose_ = timing.duration ? pose : SymbolMotion(target);
        from_ = timing.duration ? *current : single(target, reveal);
        target_ = target;
        reveal_ = reveal;
        start_ = clock_ = now;
        timing_ = timing;
        return true;
    }

    [[nodiscard]] bool cancel(std::int64_t now) {
        auto current = at(now);
        if (!current) return false;
        from_ = *current;
        pose_ = SymbolMotion(current->symbol);
        start_ = clock_ = now;
        timing_ = {};
        return true;
    }

    [[nodiscard]] std::optional<SceneSample> sample(std::int64_t now) {
        auto result = at(now);
        if (result) clock_ = now;
        return result;
    }

private:
    friend class SymbolLayer;
    static bool unit(double value) { return value >= 0 && value <= 1; }

    static SceneSample single(Symbol symbol, double reveal) {
        SceneSample result{symbol, reveal};
        result.images[0] = {symbol.artwork, 1};
        return result;
    }

    [[nodiscard]] std::optional<SceneSample> at(std::int64_t now) const {
        if (now < clock_ || !unit(from_.reveal)) return {};
        const auto pose = pose_.sample(now);
        if (!pose) return {};
        if (now == start_ || timing_.duration == 0) return from_;
        if (!active(now)) return single(target_, reveal_);

        const double t = double(now - start_) / double(timing_.duration);
        const double eased = t * t * (3 - 2 * t);
        auto result = from_;
        result.symbol = *pose;
        auto& scale = result.symbol.pose.scale;
        if (timing_.springScale) {
            // Underdamped unit step, windowed to settle exactly at the deadline.
            const double phase = 12 * t;
            const double decay = std::exp(-6 * t) * (1 - eased);
            const double response = 1 - decay * (std::cos(phase) + .5 * std::sin(phase));
            scale = std::max(0., std::lerp(from_.symbol.pose.scale, target_.pose.scale, response));
        }
        if (timing_.pulse > 0) {
            const double wave = std::sin(std::numbers::pi * t);
            scale *= 1 + timing_.pulse * wave * wave;
        }
        result.reveal = std::lerp(from_.reveal, reveal_, eased);
        std::size_t destination = result.imageCount;
        for (std::size_t i = 0; i < result.imageCount; ++i) {
            auto& image = result.images[i];
            if (image.artwork == target_.artwork) destination = i;
            image.weight *= 1 - eased;
        }
        if (destination == result.imageCount) result.images[result.imageCount++] = {target_.artwork, 0};
        result.images[destination].weight += eased;
        return result;
    }

    SymbolMotion pose_;
    SceneSample from_;
    Symbol target_;
    double reveal_;
    SceneTiming timing_;
    std::int64_t start_{}, clock_{};
};

} // namespace mir
