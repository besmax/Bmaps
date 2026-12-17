/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/session.hpp>

#include <atomic>
#include <chrono>
#include <cstdlib>
#include <future>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>
#include <thread>

namespace {

using mir::ReadToken;
using mir::Session;

#define CHECK(condition) do { if (!(condition)) { \
    std::cerr << __FILE__ << ':' << __LINE__ << " failed: " #condition "\n"; \
    std::abort(); \
} } while (false)

struct Resource final : Session::Resource {
    Resource(std::string& log, char name, bool fail) : log(log), name(name), fail(fail) {}

    void initialize() override {
        log += name;
        if (fail) throw std::runtime_error("injected failure");
    }

    ~Resource() override {
        CHECK(owner == std::this_thread::get_id());
        log += '-';
        log += name;
    }

    std::string& log;
    char name;
    bool fail;
    const std::thread::id owner = std::this_thread::get_id();
};

auto resource(std::string& log, char name, bool fail = false) {
    return std::make_unique<Resource>(log, name, fail);
}

void partialInitializationRollsBack() {
    std::string log;
    try {
        Session failed(resource(log, 'S', true), 1);
        CHECK(false);
    } catch (const std::runtime_error&) {}
    CHECK(log == "S-S");

    log.clear();
    {
        Session session(resource(log, 'S'), 1);
        try {
            session.attach(resource(log, 'A', true));
            CHECK(false);
        } catch (const std::runtime_error&) {}
        CHECK(log == "SA-A");
        CHECK(!session.accepts(session.work()));
        session.attach(resource(log, 'B'));
        CHECK(session.accepts(session.work()));
    }
    CHECK(log == "SA-AB-B-S");
}

void onlyCurrentWorkIsAccepted() {
    std::string log;
    Session session(resource(log, 'S'), 7);
    CHECK(!session.beginRead(session.work()));
    session.attach(resource(log, 'A'));
    const auto first = session.work();
    CHECK(first.revision == 7);
    CHECK(session.accepts(first));

    Session other(resource(log, 'T'), 7);
    other.attach(resource(log, 'B'));
    CHECK(!other.accepts(first));
    CHECK(!other.detach(first));
    CHECK(!other.beginRead(first));

    auto stale = first;
    ++stale.revision;
    CHECK(!session.accepts(stale));
    stale = first;
    ++stale.generation;
    CHECK(!session.accepts(stale));
    stale = first;
    ++stale.surface;
    CHECK(!session.accepts(stale));

    int cancelled = 0;
    auto read = session.beginRead(first, [&] { ++cancelled; });
    session.setRevision(7);
    CHECK(session.accepts(first));
    CHECK(cancelled == 0);
    session.setRevision(8);
    CHECK(cancelled == 1);
    session.setRevision(7);
    CHECK(!session.accepts(first));
    CHECK(!session.beginRead(first));
    CHECK(!read.complete());
    CHECK(cancelled == 1);

    const auto current = session.work();
    auto oldSurface = session.beginRead(current, [&] { ++cancelled; });
    CHECK(session.detach(current));
    CHECK(cancelled == 2);
    CHECK(!session.detach(current));
    CHECK(!session.accepts(current));
    CHECK(!session.beginRead(session.work()));
    session.attach(resource(log, 'C'));
    CHECK(!session.detach(current));
    CHECK(!oldSurface.complete());
    const auto latest = session.work();
    CHECK(session.beginRead(latest).complete());
    session.close();
    session.close();
    CHECK(!session.accepts(latest));
    CHECK(!session.beginRead(session.work()));
    CHECK(log == "SATB-AC-C-S");
}

void lifecycleIsOwnerOnly() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    session.attach(resource(log, 'A'));
    const auto work = session.work();
    std::thread worker([&] {
        auto rejected = [](auto action) {
            try {
                action();
                CHECK(false);
            } catch (const std::logic_error&) {}
        };
        rejected([&] { session.work(); });
        rejected([&] { session.setRevision(2); });
        rejected([&] { session.beginRead(work); });
        rejected([&] { session.detach(work); });
        rejected([&] { session.close(); });
    });
    worker.join();
    CHECK(session.accepts(work));
    CHECK(log == "SA");
    session.close();
    try {
        session.attach(resource(log, 'B'));
        CHECK(false);
    } catch (const std::logic_error&) {}
    CHECK(log == "SA-A-S-B");
}

void attachAndValidationRequireOwner() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    std::thread attach([&] {
        try {
            session.attach(resource(log, 'A'));
            CHECK(false);
        } catch (const std::logic_error&) {}
    });
    attach.join();
    CHECK(log == "S-A");
    session.attach(resource(log, 'B'));
    const auto work = session.work();
    std::thread validate([&] {
        try {
            session.accepts(work);
            CHECK(false);
        } catch (const std::logic_error&) {}
    });
    validate.join();
    CHECK(session.accepts(work));
}

void closeDrainsReadsRetiredByDetach() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    session.attach(resource(log, 'A'));
    int cancellations = 0;
    auto read = session.beginRead(session.work(), [&] { ++cancellations; });
    CHECK(session.detach(session.work()));
    CHECK(cancellations == 1);
    CHECK(log == "SA-A");

    std::promise<void> closing, closed;
    std::thread reader([&, start = closing.get_future(), done = closed.get_future()] {
        start.wait();
        CHECK(done.wait_for(std::chrono::milliseconds(50)) == std::future_status::timeout);
        CHECK(!read.complete());
    });
    closing.set_value();
    session.close();
    closed.set_value();
    reader.join();
    CHECK(cancellations == 1);
    CHECK(log == "SA-A-S");
}

void cancellationMayCompleteInline() {
    std::string log;
    ReadToken late;
    {
        Session session(resource(log, 'S'), 1);
        session.attach(resource(log, 'A'));
        auto finished = session.beginRead(session.work(), [] { CHECK(false); });
        CHECK(finished.complete());
        CHECK(!finished.complete());
        CHECK(!finished.cancel());
        auto abandoned = session.beginRead(session.work());
        abandoned = {};
        late = session.beginRead(session.work(), [&] {
            log += 'X';
            CHECK(!late.cancel());
            CHECK(!late.complete());
        });
        session.close();
        CHECK(log == "SA-AX-S");
    }
    CHECK(!late.complete());
    CHECK(!late.cancel());
}

void closeDrainsAllReaders() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    session.attach(resource(log, 'A'));
    std::atomic<int> signals = 0;
    auto first = session.beginRead(session.work(), [&] { ++signals; });
    auto second = session.beginRead(session.work(), [&] { ++signals; });
    std::thread worker([&] {
        while (signals.load() != 2) std::this_thread::yield();
        CHECK(!first.complete());
        CHECK(!first.complete());
        log += 'W';
        CHECK(!second.complete());
    });
    session.close();
    CHECK(log == "SA-AW-S");
    worker.join();
}

void closeDrainsConcurrentCancellation() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    session.attach(resource(log, 'A'));
    std::atomic<bool> entered = false;
    std::atomic<bool> closing = false;
    ReadToken first, second;
    first = session.beginRead(session.work(), [&] {
        CHECK(!first.complete());
        entered = true;
        while (!closing.load()) std::this_thread::yield();
        log += 'X';
    });
    second = session.beginRead(session.work(), [&] {
        CHECK(!second.complete());
        closing = true;
    });
    std::thread worker([&] { CHECK(first.cancel()); });
    while (!entered.load()) std::this_thread::yield();
    session.close();
    CHECK(log == "SA-AX-S");
    worker.join();
}

void concurrentCancelAndComplete() {
    std::string log;
    Session session(resource(log, 'S'), 1);
    session.attach(resource(log, 'A'));
    for (int i = 0; i < 64; ++i) {
        std::atomic<int> callbacks = 0;
        auto token = session.beginRead(session.work(), [&] { ++callbacks; });
        std::atomic<bool> start = false;
        bool cancelled = false;
        bool completed = false;
        std::thread worker([&, copy = token] {
            while (!start.load()) std::this_thread::yield();
            cancelled = copy.cancel();
            completed = copy.complete();
        });
        start = true;
        const bool accepted = token.complete();
        worker.join();
        CHECK(int(accepted) + int(completed) + int(cancelled) == 1);
        CHECK(callbacks == int(cancelled));
        CHECK(!token.cancel());
        CHECK(!token.complete());
    }
}

} // namespace

int main() {
    partialInitializationRollsBack();
    onlyCurrentWorkIsAccepted();
    lifecycleIsOwnerOnly();
    attachAndValidationRequireOwner();
    closeDrainsReadsRetiredByDetach();
    cancellationMayCompleteInline();
    closeDrainsAllReaders();
    closeDrainsConcurrentCancellation();
    concurrentCancelAndComplete();
}
