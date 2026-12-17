/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/raster/raster.hpp>

#include <algorithm>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <vector>

namespace mir {

enum class TileTransitionMode { instant, adaptive };
enum class TileTransitionContent { photo, labels };

/// Owner-thread policy for one registered, fixed-size region in a raster layer.
/// Times are nonnegative milliseconds from a caller-owned monotonic epoch.
class TileTransition {
public:
    using Time = std::chrono::milliseconds;

    explicit TileTransition(TileTransitionContent content) noexcept
        : TileTransition(content == TileTransitionContent::labels
                         ? TileTransitionMode::instant : TileTransitionMode::adaptive, content) {}

    explicit TileTransition(TileTransitionMode mode, TileTransitionContent content) noexcept
        : mode_(mode), durationForContent_(content == TileTransitionContent::photo ? Time{120} : Time{48}) {}

    TileTransition(const TileTransition&) = delete;
    TileTransition& operator=(const TileTransition&) = delete;

    // Register before dispatching work. Use increasing request revisions for the life
    // of this instance, including across source changes. The displayed pixels persist
    // while the current request is pending.
    [[nodiscard]] bool expect(std::uint64_t revision) noexcept {
        if (revision_ && revision <= *revision_) return false;
        revision_ = revision;
        pending_ = true;
        return true;
    }

    // Only the pending revision may replace the image. Invalid input leaves it
    // pending. Pixels are tightly packed straight RGBA8 in the size set by the
    // first accepted image. Call at the elapsed time used for the rendered frame.
    // The allowance covers the extra retained RGBA8 origin, excluding the target
    // and caller buffers. Insufficient allowance selects instant replacement.
    [[nodiscard]] bool replace(std::uint64_t revision, Time elapsed, std::span<const std::uint8_t> pixels,
                               std::optional<std::size_t> maxOverlapBytes = std::nullopt) {
        if (!pending_ || revision_ != revision || elapsed < start_ || pixels.empty()
            || pixels.size() % 4 != 0 || (!target_.empty() && pixels.size() != target_.size())) {
            return false;
        }

        const bool fade = !target_.empty() && mode_ == TileTransitionMode::adaptive
                          && (!maxOverlapBytes || pixels.size() <= *maxOverlapBytes);
        const bool interrupted = fade && active(elapsed);
        if (target_.empty()) {
            target_ = Pixels(pixels.begin(), pixels.end());
        } else if (fade && previous_.empty()) {
            Pixels next(pixels.begin(), pixels.end());
            previous_.swap(target_);
            target_.swap(next);
        } else {
            if (!fade) {
                previous_ = Pixels{};
            } else if (!interrupted) {
                previous_.swap(target_);
            } else if (!sample(elapsed, previous_)) {
                return false;
            }
            std::copy(pixels.begin(), pixels.end(), target_.begin());
        }
        start_ = elapsed;
        duration_ = fade ? durationForContent_ : Time{};
        if (interrupted) duration_ /= 2;
        premultipliedOrigin_ = interrupted;
        pending_ = false;
        return true;
    }

    // Writes premultiplied encoded-sRGB RGBA8 for one layer blend. The compositor
    // applies layer opacity once. Sampling is independent of frame cadence.
    [[nodiscard]] bool sample(Time elapsed, std::span<std::uint8_t> output) const noexcept {
        if (target_.empty() || elapsed < start_ || output.size() != target_.size()) return false;
        if (!active(elapsed)) return mixRasterRgba8(target_, target_, 1, output);

        const Time age = elapsed - start_;
        if (premultipliedOrigin_) {
            mixFromDisplayed(age, output);
            return true;
        }
        const double fraction = static_cast<double>(age.count()) / static_cast<double>(duration_.count());
        return mixRasterRgba8(previous_, target_, fraction, output);
    }

    [[nodiscard]] bool active(Time elapsed) const noexcept {
        return elapsed >= start_ && elapsed - start_ < duration_;
    }

    [[nodiscard]] std::size_t overlapBytes() const noexcept { return previous_.size(); }

    // Discard the completed origin. Samples before the completion are then stale.
    void releaseCompleted(Time elapsed) noexcept {
        if (previous_.empty() || elapsed < start_ || active(elapsed)) return;
        start_ += duration_;
        duration_ = Time{};
        previous_ = Pixels{};
    }

private:
    using Pixels = std::vector<std::uint8_t>;

    void mixFromDisplayed(Time age, std::span<std::uint8_t> output) const noexcept {
        // The interrupted origin already carries alpha. Keep precision on the
        // new straight endpoint and round once, even when writing over the origin.
        const auto numerator = age.count();
        const auto duration = duration_.count();
        const auto denominator = 255 * duration;
        for (std::size_t offset = 0; offset < target_.size(); offset += 4) {
            const auto alpha = static_cast<unsigned>(target_[offset + 3]);
            for (std::size_t channel = 0; channel < 4; ++channel) {
                const auto index = offset + channel;
                const auto from = 255u * previous_[index];
                const auto to = (channel == 3 ? 255u : alpha) * target_[index];
                const auto sum = from * (duration - numerator) + to * numerator;
                output[index] = static_cast<std::uint8_t>((sum + denominator / 2) / denominator);
            }
        }
    }

    TileTransitionMode mode_;
    Time durationForContent_;
    std::optional<std::uint64_t> revision_;
    Pixels target_;
    Pixels previous_;
    Time start_{};
    Time duration_{};
    bool pending_ = false;
    bool premultipliedOrigin_ = false;
};

} // namespace mir
