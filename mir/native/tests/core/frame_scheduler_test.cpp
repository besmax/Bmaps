/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/frame_scheduler.hpp>
#include <mir/core/session.hpp>

#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <memory>

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "line %d failed: %s\n", __LINE__, #condition); \
    std::abort(); \
} } while (false)

namespace {
using namespace std::chrono_literals;
using mir::FrameScheduler;

void wakeups() {
    FrameScheduler frames;
    FrameScheduler::Time now{};
    frames.requestFrame();
    frames.setAnimationDeadline(now);
    CHECK(!frames.nextWakeup(now));
    CHECK(!frames.beginFrame(now));

    frames.attach();
    CHECK(frames.nextWakeup(now) == now);
    auto first = frames.beginFrame(now);
    CHECK(first);
    CHECK(!frames.nextWakeup(now));
    frames.requestFrame();
    frames.requestFrame();
    CHECK(!frames.beginFrame(now));
    CHECK(!frames.nextWakeup(now));
    frames.finishFrame(*first);
    CHECK(frames.nextWakeup(now) == now);
    auto second = frames.beginFrame(now);
    CHECK(second);
    frames.finishFrame(*second);
    now += 1h;
    CHECK(!frames.nextWakeup(now));
    CHECK(!frames.beginFrame(now));
}

void animationDeadlines() {
    FrameScheduler frames;
    FrameScheduler::Time now{};
    frames.attach();
    frames.finishFrame(frames.beginFrame(now).value());
    const auto deadline = now + 16ms;
    frames.setAnimationDeadline(deadline);
    CHECK(frames.nextWakeup(now) == deadline);
    CHECK(!frames.beginFrame(deadline - 1ns));
    frames.requestFrame();
    CHECK(frames.nextWakeup(now) == now);
    frames.finishFrame(frames.beginFrame(now).value());
    CHECK(frames.nextWakeup(now) == deadline);
    auto animated = frames.beginFrame(deadline);
    CHECK(animated);
    frames.setAnimationDeadline(deadline + 16ms);
    CHECK(!frames.nextWakeup(deadline));
    frames.finishFrame(*animated);
    now = deadline + 20ms;
    CHECK(frames.nextWakeup(now) == now);
    frames.finishFrame(frames.beginFrame(now).value());
    CHECK(!frames.nextWakeup(now));
    frames.setAnimationDeadline(now + 16ms);
    frames.setAnimationDeadline(std::nullopt);
    CHECK(!frames.nextWakeup(now));
}

struct Resource final : mir::Session::Resource {
    void initialize() override {}
};

void sessionLifecycle() {
    FrameScheduler::Time now{};
    mir::Session session(std::make_unique<Resource>(), 1);
    CHECK(!session.nextWakeup(now));
    session.attach(std::make_unique<Resource>());
    const auto oldSurface = session.work();
    auto oldFrame = session.beginFrame(now).value();
    session.requestFrame();
    session.setAnimationDeadline(now + 16ms);
    CHECK(session.detach(oldSurface));
    session.requestFrame();
    CHECK(!session.nextWakeup(now));
    session.attach(std::make_unique<Resource>());
    auto replacement = session.beginFrame(now).value();
    CHECK(!session.detach(oldSurface));
    session.finishFrame(oldFrame);
    session.setRevision(2);
    CHECK(!session.beginFrame(now));
    session.finishFrame(replacement);
    CHECK(session.nextWakeup(now) == now);
    session.finishFrame(session.beginFrame(now).value());
    session.setRevision(2);
    CHECK(!session.nextWakeup(now));
    session.requestFrame();
    CHECK(session.nextWakeup(now) == now);
    session.close();
    CHECK(!session.nextWakeup(now));
}
}

int main() {
    FrameScheduler frames;
    FrameScheduler::Time now{};
    frames.attach();
    auto old = frames.beginFrame(now).value();
    frames.setAnimationDeadline(now + 1s);
    frames.attach();
    CHECK(frames.nextWakeup(now) == now);
    auto current = frames.beginFrame(now).value();
    frames.finishFrame(old);
    frames.requestFrame();
    CHECK(!frames.nextWakeup(now));
    frames.finishFrame(current);
    frames.finishFrame(frames.beginFrame(now).value());
    CHECK(!frames.nextWakeup(now));

    wakeups();
    animationDeadlines();
    sessionLifecycle();
}
