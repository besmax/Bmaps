/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_requests.hpp>

#include <array>
#include <cstdio>
#include <cstdlib>
#include <initializer_list>
#include <limits>
#include <memory>
#include <span>
#include <stdexcept>
#include <thread>
#include <type_traits>
#include <utility>
#include <vector>

namespace {

using namespace mir;
using enum TilePriority;

static_assert(!std::is_copy_constructible_v<TileRead>);

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "line %d: %s\n", __LINE__, #condition); std::abort(); \
} } while (false)

struct Resource : Session::Resource {
    void initialize() override {}
};

const TileKey a{"base", 4, 2, 1};
const TileKey b{"base", 4, 3, 1};
const TileKey c{"base", 4, 2, 2};
const TileKey d{"base", 5, 2, 1};
const TileKey e{"shade", 4, 2, 1};

struct Replay {
    Session session{std::make_unique<Resource>(), 7};
    TileRequests requests;

    explicit Replay(TileRequests::Limits limits) : requests(session, limits) {
        session.attach(std::make_unique<Resource>());
    }

    void plan(std::initializer_list<TileDemand> demands, LocalPoint motion = {}) {
        CHECK(requests.update(session.work(), std::span(demands), motion));
    }

    TileRead take(const TileKey& expected) {
        auto read = requests.next();
        CHECK(read && !read->cancelled());
        CHECK(read->key() == expected);
        return std::move(*read);
    }

    void deliver(const TileKey& expected) {
        auto result = take(expected).complete();
        CHECK(result.key() == expected);
        CHECK(requests.accept(result));
        CHECK(!requests.accept(result));
    }
};

void priorityReplay() {
    Replay r({.queued = 5, .concurrent = 1, .prefetch = 1});
    r.plan({{e, Prefetch, {1, 0}}, {b, Detail}, {c, Detail}, {a, Prefetch, {1, 1}},
            {d, Uncovered}, {a, Uncovered}, {b, Detail}}, {1, 0});
    for (const auto& key : {d, a, b, c, e}) r.deliver(key);
    CHECK(!r.requests.next());
}

void boundedQueue() {
    Replay r({.queued = 2, .concurrent = 1, .prefetch = 1});
    std::vector<TileDemand> demands(10000, {a, Prefetch, {2, 1}});
    demands.push_back({b, Detail});
    demands.push_back({c, Detail});
    demands.push_back({d, Uncovered});
    CHECK(r.requests.update(r.session.work(), demands, {1, 0}));
    r.deliver(d);
    r.deliver(b);
    CHECK(!r.requests.next());

    r.plan({{a, Detail}, {b, Detail}});
    auto active = r.take(a);
    r.plan({{a, Uncovered}, {c, Detail}, {d, Detail}, {a, Detail}});
    CHECK(!active.cancelled());
    CHECK(!r.requests.next());
    CHECK(r.requests.accept(active.complete()));
    r.deliver(c);
    r.deliver(d);
    CHECK(!r.requests.next());
}

void directionAndPrefetchBudget() {
    Replay r({.queued = 5, .concurrent = 3, .prefetch = 1});
    const double inf = std::numeric_limits<double>::infinity();
    r.plan({{a, Prefetch, {1, 0}}});
    CHECK(!r.requests.next());
    r.plan({{a, Prefetch, {-2, -3}}, {b, Prefetch, {1, -1}}, {c, Prefetch, {inf, 2}},
            {d, Prefetch, {-1, 3}}, {e, Prefetch, {2, 2}}}, {1, 1});
    auto ahead = r.take(d);
    CHECK(!r.requests.next());
    r.plan({{d, Prefetch, {-1, 3}}, {e, Prefetch, {2, 2}}}, {1, 1});
    CHECK(!r.requests.next());
    r.plan({{d, Prefetch, {-1, 3}}, {a, Prefetch, {-2, -3}}}, {-1, -1});
    CHECK(ahead.cancelled());
    CHECK(!r.requests.accept(ahead.complete()));
    r.deliver(a);
    CHECK(!r.requests.next());
}

void preemptionAndBackpressure() {
    Replay r({.queued = 4, .concurrent = 2, .prefetch = 2});
    r.plan({{a, Prefetch, {1, 0}}, {b, Prefetch, {1, 0}}}, {1, 0});
    auto first = r.take(a);
    auto second = r.take(b);
    for (int frame = 0; frame < 20; ++frame) {
        r.plan({{a, Detail}, {b, Prefetch, {1, 0}}, {c, Detail}}, {1, 0});
        CHECK(!first.cancelled());
        CHECK(second.cancelled());
        CHECK(!r.requests.next());
    }
    auto stopped = second.complete();
    CHECK(!r.requests.next());
    CHECK(!r.requests.accept(stopped));
    auto visible = r.take(c);
    r.plan({{d, Uncovered}, {e, Detail}});
    CHECK(visible.cancelled() && first.cancelled());
    CHECK(!r.requests.next());
    CHECK(!r.requests.accept(first.complete()));
    auto replacement = r.take(d);
    CHECK(!r.requests.next());
    CHECK(!r.requests.accept(visible.complete()));
    r.deliver(e);
    CHECK(r.requests.accept(replacement.complete()));
}

void sameKeyAndLatePosts() {
    Replay r({.queued = 3, .concurrent = 2, .prefetch = 0});
    r.plan({{a, Detail}, {b, Prefetch, {1, 0}}}, {1, 0});
    auto old = r.take(a);
    CHECK(!r.requests.next());
    r.plan({});
    r.plan({{a, Uncovered}});
    CHECK(old.cancelled());
    CHECK(!r.requests.next());
    auto oldPost = old.complete();
    CHECK(!r.requests.accept(oldPost));
    auto posted = r.take(a).complete();
    r.plan({});
    r.plan({{a, Detail}});
    CHECK(!r.requests.accept(posted));
    auto current = r.take(a);
    CHECK(!r.requests.accept(posted));
    CHECK(!r.requests.accept(oldPost));
    CHECK(r.requests.accept(current.complete()));
}

void generationAndSurface() {
    Replay r({.queued = 3, .concurrent = 2, .prefetch = 0});
    auto initial = r.session.work();
    r.plan({{a, Detail}, {b, Detail}, {c, Detail}});
    auto posted = r.take(a).complete();
    auto reading = r.take(b);
    r.session.setRevision(8);
    CHECK(reading.cancelled());
    r.session.setRevision(7);
    CHECK(!r.requests.accept(posted));
    CHECK(!r.requests.accept(reading.complete()));
    CHECK(!r.requests.next());
    r.plan({{a, Detail}, {b, Detail}, {c, Detail}});
    CHECK(!r.requests.update(initial, {}));
    auto beforeDetach = r.take(a).complete();
    auto outstanding = r.take(b);
    CHECK(r.session.detach(r.session.work()));
    CHECK(outstanding.cancelled());
    CHECK(!r.requests.update(r.session.work(), {}));
    CHECK(!r.requests.next());
    r.session.attach(std::make_unique<Resource>());
    CHECK(!r.requests.accept(beforeDetach));
    CHECK(!r.requests.accept(outstanding.complete()));
    CHECK(!r.requests.next());
    r.plan({{a, Detail}});
    r.deliver(a);
}

void workerLifetime() {
    Replay r({.queued = 2, .concurrent = 1, .prefetch = 0});
    r.plan({{a, Uncovered}, {b, Detail}});
    { auto abandoned = r.take(a); }
    auto worker = r.take(b);
    std::thread reader([read = std::move(worker)]() mutable {
        while (!read.cancelled()) std::this_thread::yield();
        // Source access is over. Dropping the worker must unblock close.
    });
    r.session.close();
    reader.join();
    CHECK(!r.requests.next());

    Replay posted({.queued = 1, .concurrent = 1, .prefetch = 0});
    posted.plan({{a, Detail}});
    auto result = posted.take(a).complete();
    posted.session.close();
    CHECK(!posted.requests.accept(result));
}

void ownerAndSchedulerIdentity() {
    Replay r({.queued = 2, .concurrent = 1, .prefetch = 1});
    r.plan({{a, Detail}});
    std::thread wrong([&] {
        try {
            (void)r.requests.next();
            CHECK(false);
        } catch (const std::logic_error&) {}
    });
    wrong.join();
    auto other = std::make_unique<TileRequests>(r.session, TileRequests::Limits{2, 1, 1});
    const std::array demand{TileDemand{a, Detail}};
    CHECK(other->update(r.session.work(), demand));
    auto pending = other->next();
    CHECK(pending);
    auto result = r.take(a).complete();
    CHECK(!other->accept(result));
    other.reset();
    CHECK(pending->cancelled());
    CHECK(r.requests.accept(result));
}

} // namespace

int main() {
    priorityReplay();
    boundedQueue();
    directionAndPrefetchBudget();
    preemptionAndBackpressure();
    sameKeyAndLatePosts();
    generationAndSurface();
    workerLifetime();
    ownerAndSchedulerIdentity();
}
