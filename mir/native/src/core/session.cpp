/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/session.hpp>

#include <atomic>
#include <condition_variable>
#include <mutex>
#include <stdexcept>
#include <unordered_map>
#include <utility>

namespace mir {

// Unwinding through cancellation could release the source before its readers drain.
static void requestCancellation(const std::function<void()>& cancel) noexcept {
    if (cancel) cancel();
}

struct ReadToken::Group {
    std::mutex mutex;
    std::condition_variable drained;
    std::unordered_map<State*, std::function<void()>> pending;
    std::size_t outstanding = 0;

    void release() noexcept {
        std::lock_guard lock(mutex);
        if (--outstanding == 0) drained.notify_one();
    }
};

struct ReadToken::State {
    std::shared_ptr<Group> group;
    bool finished = false;

    State(std::shared_ptr<Group> reads, std::function<void()> cancel) : group(std::move(reads)) {
        std::lock_guard lock(group->mutex);
        group->pending[this] = std::move(cancel);
        ++group->outstanding;
    }

    ~State() { finish(); }

    bool finish() noexcept {
        bool accepted;
        {
            std::unique_lock lock(group->mutex);
            if (finished) return false;
            finished = true;
            auto node = group->pending.extract(this);
            accepted = !node.empty();
            lock.unlock(); // Destroy callback captures outside the lock.
        }
        group->release();
        return accepted;
    }
};

bool ReadToken::complete() const noexcept {
    const auto state = state_;
    return state && state->finish();
}

bool ReadToken::cancel() const noexcept {
    if (!state_) return false;
    const auto group = state_->group;
    {
        std::unique_lock lock(group->mutex);
        auto node = group->pending.extract(state_.get());
        if (node.empty()) return false;
        // A synchronous acknowledgement can finish the read before the callback returns.
        ++group->outstanding;
        lock.unlock();
        requestCancellation(node.mapped());
    }
    group->release();
    return true;
}

Session::Session(std::unique_ptr<Resource> source, std::uint64_t revision)
    : source_(std::move(source)), reads_(std::make_shared<ReadToken::Group>()) {
    if (!source_) throw std::invalid_argument("Missing source");
    static std::atomic<std::uint64_t> nextSession{1};
    work_ = {nextSession.fetch_add(1, std::memory_order_relaxed), revision, 1, 0};
    source_->initialize();
}

Session::~Session() {
    close();
}

void Session::checkOwner() const {
    if (owner_ != std::this_thread::get_id()) throw std::logic_error("Wrong session thread");
}

void Session::attach(std::unique_ptr<Resource> surface) {
    checkOwner();
    if (!source_ || surface_) throw std::logic_error("Session must be open and detached");
    if (!surface) throw std::invalid_argument("Missing surface");
    surface->initialize();
    surface_ = std::move(surface);
    ++work_.surface;
    frames_.attach();
}

bool Session::detach(Work target) {
    if (!accepts(target)) return false;
    invalidate(true);
    return true;
}

void Session::setRevision(std::uint64_t revision) {
    checkOwner();
    if (!source_) throw std::logic_error("Session is closed");
    if (revision == work_.revision) return;
    work_.revision = revision;
    ++work_.generation;
    frames_.requestFrame();
    invalidate(false);
}

Session::Work Session::work() const {
    checkOwner();
    return work_;
}

bool Session::accepts(Work target) const {
    checkOwner();
    return surface_ && target == work_;
}

void Session::requestFrame() {
    checkOwner();
    frames_.requestFrame();
}

void Session::setAnimationDeadline(std::optional<FrameScheduler::Time> deadline) {
    checkOwner();
    frames_.setAnimationDeadline(deadline);
}

std::optional<FrameScheduler::Time> Session::nextWakeup(FrameScheduler::Time now) const {
    checkOwner();
    return frames_.nextWakeup(now);
}

std::optional<FrameScheduler::Frame> Session::beginFrame(FrameScheduler::Time now) {
    checkOwner();
    return frames_.beginFrame(now);
}

void Session::finishFrame(FrameScheduler::Frame frame) {
    checkOwner();
    frames_.finishFrame(frame);
}

ReadToken Session::beginRead(Work target, std::function<void()> cancel) {
    ReadToken token;
    if (accepts(target)) {
        token.state_ = std::make_shared<ReadToken::State>(reads_, std::move(cancel));
    }
    return token;
}

void Session::invalidate(bool detachSurface) noexcept {
    // Retire the entire generation before any callback can complete another read.
    decltype(reads_->pending) retired;
    {
        std::lock_guard lock(reads_->mutex);
        retired.swap(reads_->pending);
    }
    if (detachSurface) {
        frames_.detach();
        surface_.reset();
    }
    for (auto& [state, cancel] : retired) {
        requestCancellation(cancel);
    }
}

void Session::close() {
    checkOwner();
    teardown();
}

void Session::teardown() noexcept {
    if (!source_) return;
    auto source = std::move(source_);
    invalidate(true);
    std::unique_lock lock(reads_->mutex);
    reads_->drained.wait(lock, [&] { return reads_->outstanding == 0; });
}

} // namespace mir
