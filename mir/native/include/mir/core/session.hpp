/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/frame_scheduler.hpp>

#include <cstdint>
#include <functional>
#include <memory>
#include <thread>

namespace mir {

/// Copies share one read. Any thread may request cancellation or finish the read.
/// cancel() only requests a stop. The reader must complete after its last source
/// access or drop the last copy. Only a completion that beats cancellation returns true.
class ReadToken {
public:
    ReadToken() = default;
    explicit operator bool() const noexcept { return bool(state_); }
    bool cancel() const noexcept;
    bool complete() const noexcept;

private:
    friend class Session;
    struct Group;
    struct State;
    std::shared_ptr<State> state_;
};

/// Owns source and surface resources, frame scheduling and read retirement on its constructing
/// thread. A Work value identifies one session, revision, generation and surface; revalidate
/// it after asynchronous work and before publishing the result.
class Session {
public:
    struct Work {
        std::uint64_t session{}, revision{}, generation{}, surface{};
        bool operator==(const Work&) const = default;
    };

    /// Destruction must also release resources acquired before initialize() throws.
    struct Resource {
        virtual ~Resource() = default;
        virtual void initialize() = 0;
    };

    /// All Session operations, including destruction, belong to the constructing thread.
    Session(std::unique_ptr<Resource> source, std::uint64_t revision);
    ~Session();
    Session(const Session&) = delete;
    Session& operator=(const Session&) = delete;

    void attach(std::unique_ptr<Resource> surface);
    bool detach(Work target);
    void setRevision(std::uint64_t revision);
    /// Captures the current work identity. Copy the value when dispatching a source read.
    Work work() const;
    /// Tests whether this work still belongs to the active attachment and source revision.
    bool accepts(Work target) const;

    void requestFrame();
    void setAnimationDeadline(std::optional<FrameScheduler::Time> deadline);
    std::optional<FrameScheduler::Time> nextWakeup(FrameScheduler::Time now) const;
    std::optional<FrameScheduler::Frame> beginFrame(FrameScheduler::Time now);
    void finishFrame(FrameScheduler::Frame frame);

    /// Cancellation may complete inline. Throwing from a callback terminates the process.
    /// Callbacks must not mutate the session.
    /// They must own their targets because cancellation can race the final source access.
    /// Revalidate the work on the owner thread before consuming a queued result.
    ReadToken beginRead(Work target, std::function<void()> cancel = {});

    /// Detach, signal cancellation, then wait for readers and callbacks before source release.
    /// Readers must be able to finish without dispatching back to the owner.
    void close();

private:
    void checkOwner() const;
    void invalidate(bool detachSurface) noexcept;
    void teardown() noexcept;

    const std::thread::id owner_ = std::this_thread::get_id();
    std::unique_ptr<Resource> source_;
    std::unique_ptr<Resource> surface_;
    std::shared_ptr<ReadToken::Group> reads_;
    Work work_{};
    FrameScheduler frames_;
};

} // namespace mir
