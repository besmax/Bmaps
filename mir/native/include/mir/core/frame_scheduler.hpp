/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <chrono>
#include <cstdint>
#include <optional>

namespace mir {

/// Owner-thread scheduler. The host rechecks nextWakeup after events and frame completion.
class FrameScheduler {
public:
    using Time = std::chrono::steady_clock::time_point;
    using Frame = std::uint64_t;

    void attach() noexcept {
        detach();
        attached_ = true;
        requestFrame();
    }

    void detach() noexcept {
        attached_ = false;
        dirty_ = false;
        animation_.reset();
        inFlight_.reset();
    }

    void requestFrame() noexcept { dirty_ = attached_; }

    /// One animation sample. The animator supplies its next deadline while rendering.
    void setAnimationDeadline(std::optional<Time> deadline) noexcept {
        if (attached_) animation_ = deadline;
    }

    std::optional<Time> nextWakeup(Time now) const noexcept {
        if (!attached_ || inFlight_) return std::nullopt;
        if (dirty_ || (animation_ && *animation_ <= now)) return now;
        return animation_;
    }

    /// Claims one due frame. No frame is returned while detached, before its deadline or with a frame in flight.
    std::optional<Frame> beginFrame(Time now) noexcept {
        if (nextWakeup(now) != now) return std::nullopt;
        dirty_ = false;
        if (animation_ && *animation_ <= now) animation_.reset();
        inFlight_ = ++sequence_;
        return inFlight_;
    }

    /// Tokens are local to this scheduler. Late completions from a retired surface are harmless.
    void finishFrame(Frame frame) noexcept {
        if (inFlight_ == frame) inFlight_.reset();
    }

private:
    bool attached_ = false;
    bool dirty_ = false;
    std::optional<Time> animation_;
    std::optional<Frame> inFlight_;
    Frame sequence_ = 0;
};

} // namespace mir
