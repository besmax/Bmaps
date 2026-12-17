/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/marker_images.hpp>
#include <mir/markers/symbols.hpp>

#undef NDEBUG
#include <cassert>
#include <limits>
#include <map>
#include <vector>

namespace {
using namespace mir;
using Pixels = std::vector<std::uint8_t>;

constexpr MarkerImageLimits limits{
    .decodedBytes = 24, .decodedSlots = 3, .gpuBytes = 24, .gpuSlots = 3,
    .pendingJobs = 3, .uploadsPerFrame = 2, .uploadBytesPerFrame = 16
};
constexpr MarkerImageRequest a{{1, 1, 2, 1}}, b{{2, 1, 2, 1}}, c{{3, 1, 2, 1}};
constexpr MarkerImageRequest revised{{1, 2, 2, 1}}, large{{1, 1, 2, 2}};

struct Backend : MarkerImageBackend {
    std::map<MarkerImageSlot, Pixels> live;
    std::size_t attempts{}, destroyed{};
    bool fail{};

    bool upload(MarkerImageSlot slot, MarkerImageKey key, std::span<const std::uint8_t> pixels) override {
        ++attempts;
        assert(slot.generation && slot.id && !live.contains(slot));
        assert(pixels.size() == std::size_t(key.width) * key.height * 4);
        if (fail) return false;
        live.emplace(slot, Pixels(pixels.begin(), pixels.end()));
        return true;
    }

    void destroy(MarkerImageSlot slot) override {
        assert(live.erase(slot) == 1);
        ++destroyed;
    }
};

void unchangedResidents() {
    Backend backend;
    MarkerImages images(limits, backend);
    assert(images.attach(7));
    const MarkerImageRequest visible[]{a, b, a};
    const auto first = images.frame(7, 1, visible).value();
    for (auto job : first.jobs) assert(images.decoded(job, Pixels(8)));
    const auto uploaded = images.frame(7, 2, visible).value();
    const auto warm = images.frame(7, 3, visible).value();
    assert(warm.reusedBindings && warm.slots == uploaded.slots && !warm.uploads && warm.jobs.empty());
    const MarkerImageRequest conflict[]{a, revised, a};
    assert(!images.frame(7, 4, conflict));
    const MarkerImageRequest reordered[]{b, a, b};
    const auto swapped = images.frame(7, 4, reordered).value();
    assert(!swapped.reusedBindings && swapped.slots[0] == uploaded.slots[1]);
    assert(images.frame(7, 5, reordered)->reusedBindings);
    const MarkerImageRequest changed[]{b, revised, b};
    const auto refresh = images.frame(7, 6, changed).value();
    assert(!refresh.reusedBindings && !refresh.slots[1] && refresh.jobs.size() == 1);
    assert(images.decoded(refresh.jobs.front(), Pixels(8)));
    assert(images.complete(7, 4) && images.detach(7) && backend.live.size() == 2);
    assert(images.attach(8) && images.complete(7, 6) && backend.live.empty());
    assert(images.frame(8, 1, reordered)->jobs.size() == 2);
    assert(images.detach(8));
}

void sharedArtwork() {
    Backend backend;
    MarkerImages images(limits, backend);
    assert(images.attach(7));
    Symbol first{1, 0, {}, {}, {44, 2}};
    Symbol second{2, 1, {}, {2, 45, .5}, first.artwork};
    auto thumbnail = [](const Symbol& symbol) {
        return MarkerImageRequest{{symbol.artwork.id, symbol.artwork.revision, 2, 1}};
    };
    MarkerImageRequest visible[]{thumbnail(first), thumbnail(second)};
    auto loading = images.frame(7, 1, visible);
    assert(loading && loading->jobs.size() == 1 && loading->slots.size() == 2);
    assert(!loading->slots[0] && !loading->slots[1] && !loading->uploads);
    auto job = loading->jobs.front();
    assert(job.key == visible[0].key && job.generation == 7);
    assert(images.frame(7, 2, visible)->jobs.empty());
    Pixels rgba{10, 20, 30, 40, 50, 60, 70, 80};
    assert(images.decoded(job, rgba));
    rgba[0] = 0;
    assert(!images.decoded(job, rgba));
    auto ready = images.frame(7, 3, visible);
    assert(ready->uploads == 1 && ready->uploadBytes == 8);
    auto slot = ready->slots[0].value();
    assert(ready->slots[1] == slot && backend.live.at(slot)[0] == 10);
    first.pose.scale = 4;
    visible[0] = thumbnail(first);
    auto moving = images.frame(7, 4, visible);
    assert(moving->slots == ready->slots && !moving->uploads && moving->jobs.empty());
    assert(images.complete(7, 3));
    assert(images.detach(7));
    assert(backend.live.contains(slot));
    assert(images.complete(7, 4));
    assert(backend.live.empty());
}

void priorityAndQuotas() {
    Backend backend;
    auto budget = limits;
    budget.pendingJobs = 2;
    budget.uploadsPerFrame = 1;
    MarkerImages images(budget, backend);
    assert(images.attach(1));
    const MarkerImageRequest visible[]{a, b, {c.key, 2}, {b.key, 4}};
    auto load = images.frame(1, 1, visible);
    assert(load->jobs.size() == 2 && load->jobs[0].key == b.key && load->jobs[1].key == c.key);
    assert(images.usage().pendingJobs == 2);
    assert(images.decoded(load->jobs[1], Pixels(8)));
    assert(images.decoded(load->jobs[0], Pixels(8)));
    auto next = images.frame(1, 2, visible);
    assert(next->uploads == 1 && next->slots[1] && next->slots[1] == next->slots[3]);
    assert(!next->slots[0] && !next->slots[2]);
    assert(next->jobs.size() == 1 && next->jobs.front().key == a.key);
    assert(images.decoded(next->jobs[0], Pixels(8)));
    auto third = images.frame(1, 3, visible);
    assert(third->slots[2] && !third->slots[0] && third->uploads == 1);
    assert(images.frame(1, 4, visible)->slots[0]);
    assert(images.usage().gpuBytes == 24 && images.usage().gpuSlots == 3);
    assert(images.complete(1, 4) && images.detach(1));
    assert(backend.destroyed == 3);
}

void resolutionsAndBytes() {
    Backend backend;
    auto budget = limits;
    budget.gpuBytes = 24;
    MarkerImages images(budget, backend);
    assert(images.attach(1));
    const MarkerImageRequest sizes[]{large, a, b};
    auto load = images.frame(1, 1, sizes);
    assert(load->jobs.size() == 2 && load->jobs[1].key == a.key);
    assert(images.usage().decodedBytes == 24 && images.usage().decodedSlots == 2);
    assert(images.decoded(load->jobs[0], Pixels(16)));
    assert(images.decoded(load->jobs[1], Pixels(8)));
    auto first = images.frame(1, 2, sizes);
    assert(first->slots[0] && !first->slots[1] && first->uploadBytes == 16);
    auto next = images.frame(1, 3, sizes);
    assert(next->slots[0] != next->slots[1] && next->slots[1] && !next->slots[2]);
    assert(images.complete(1, 3));
    const MarkerImageRequest reordered[]{b, a, large};
    auto stable = images.frame(1, 4, reordered);
    assert(!stable->slots[0] && stable->jobs.empty() && stable->uploads == 0);
    assert(stable->slots[2] == next->slots[0] && stable->slots[1] == next->slots[1]);
    assert(images.complete(1, 4) && images.detach(1));
}

void revisionsAndFences() {
    Backend backend;
    auto budget = limits;
    budget.gpuSlots = 1;
    MarkerImages images(budget, backend);
    assert(images.attach(4));
    const MarkerImageRequest original[]{a}, replacement[]{revised};
    auto job = images.frame(4, 1, original)->jobs.at(0);
    assert(images.decoded(job, Pixels(8)));
    auto old = images.frame(4, 2, original)->slots[0].value();
    auto change = images.frame(4, 3, replacement);
    assert(!change->slots[0] && change->jobs.size() == 1);
    assert(images.decoded(change->jobs[0], Pixels(8, 7)));
    assert(!images.frame(4, 4, replacement)->slots[0]);
    assert(backend.live.contains(old) && images.usage().gpuSlots == 1);
    assert(!images.complete(4, 5) && !images.complete(5, 2));
    assert(images.complete(4, 1) && backend.live.contains(old));
    assert(images.complete(4, 2) && backend.live.empty());
    auto fresh = images.frame(4, 5, replacement)->slots[0].value();
    assert(old != fresh && backend.live.at(fresh)[0] == 7);
    assert(images.attach(5));
    assert(!images.frame(4, 6, original) && !images.detach(4));
    auto reload = images.frame(5, 1, replacement);
    assert(!reload->slots[0] && images.decoded(reload->jobs.at(0), Pixels(8)));
    assert(images.complete(5, 1) && backend.live.contains(fresh));
    assert(images.complete(4, 5) && backend.live.empty());
    auto restored = images.frame(5, 2, replacement)->slots[0].value();
    assert(restored.generation == 5 && !images.complete(4, 5));
    assert(images.complete(5, 2) && images.detach(5));
}

void staleJobs() {
    Backend backend;
    MarkerImages images(limits, backend);
    const MarkerImageRequest before[]{a}, after[]{revised};
    assert(!images.attach(0) && !images.frame(1, 1, before));
    assert(images.attach(1) && !images.attach(1));
    auto old = images.frame(1, 1, before)->jobs.at(0);
    auto current = images.frame(1, 2, after)->jobs.at(0);
    assert(!images.decoded(old, Pixels(8)));
    auto forged = current;
    forged.key = a.key;
    assert(!images.decoded(forged, Pixels(8)));
    assert(images.frame(1, 3, {}));
    auto retry = images.frame(1, 4, after)->jobs.at(0);
    assert(retry.id != current.id && !images.decoded(current, Pixels(8)));
    assert(images.attach(2));
    auto latest = images.frame(2, 1, after)->jobs.at(0);
    assert(!images.decoded(retry, Pixels(8)));
    assert(!images.decoded(latest, Pixels(9)) && !images.usage().pendingJobs);
    auto failed = images.frame(2, 2, after)->jobs.at(0);
    assert(!images.decoded(failed, {}));
    assert(images.usage().decodedBytes == 0 && backend.attempts == 0);
    assert(images.detach(2));
}

void pressureAndEviction() {
    Backend backend;
    auto budget = limits;
    budget.decodedSlots = 1;
    budget.gpuSlots = 2;
    MarkerImages images(budget, backend);
    assert(images.attach(1));
    const MarkerImageRequest visible[]{a, b};
    auto first = images.frame(1, 1, visible);
    assert(first->jobs.size() == 1 && images.decoded(first->jobs[0], Pixels(8)));
    auto second = images.frame(1, 2, visible);
    assert(second->jobs.size() == 1 && images.decoded(second->jobs[0], Pixels(8)));
    auto both = images.frame(1, 3, visible);
    assert(both->slots[0] && both->slots[1] && images.complete(1, 3));
    std::vector<MarkerImageRequest> dense;
    for (std::uint64_t id = 10000; id > 0; --id) dense.push_back({{id, 1, 2, 1}});
    auto stable = images.frame(1, 4, dense);
    assert(stable->jobs.empty() && stable->uploads == 0 && stable->slots.back() == both->slots[0]);
    dense[0].priority = 1;
    auto priority = images.frame(1, 5, dense);
    assert(priority->jobs.size() == 1 && priority->jobs[0].key == dense[0].key);
    assert(images.decoded(priority->jobs[0], Pixels(8)));
    assert(images.complete(1, 5));
    auto promoted = images.frame(1, 6, dense);
    assert(promoted->slots.front() && backend.destroyed == 1 && backend.live.size() == 2);
    assert(images.complete(1, 6) && images.detach(1));
}

void limitsAndUploadFailure() {
    Backend backend;
    auto budget = limits;
    budget.decodedBytes = 8;
    budget.uploadsPerFrame = 1;
    MarkerImages images(budget, backend);
    assert(images.attach(1));
    constexpr int huge = std::numeric_limits<int>::max();
    const MarkerImageRequest visible[]{ {{3, 1, huge, huge}}, {{4, 1, 0, 1}}, {{5, 1, 2, -2}}, large, a, b };
    auto first = images.frame(1, 1, visible);
    assert(first->jobs.size() == 1 && first->jobs[0].key == a.key);
    assert(images.usage().decodedBytes == 8);
    assert(images.frame(1, 2, {}));
    assert(images.frame(1, 3, visible)->jobs.empty());
    assert(!images.decoded(first->jobs[0], Pixels(8)));
    auto retry = images.frame(1, 4, visible)->jobs.at(0);
    assert(images.decoded(retry, Pixels(8)));
    backend.fail = true;
    auto failed = images.frame(1, 5, visible);
    assert(!failed->slots[4] && backend.attempts == 1 && !images.usage().gpuBytes);
    assert(!images.frame(1, 5, visible) && !images.frame(1, 4, visible));
    backend.fail = false;
    auto ready = images.frame(1, 6, visible);
    assert(ready->slots[4] && ready->uploads == 1 && backend.attempts == 2);
    assert(ready->jobs.size() == 1 && !images.decoded(ready->jobs[0], {}));
    assert(images.complete(1, 6) && images.detach(1));
}
void priorityChangeWhileBusy() {
    Backend backend;
    auto budget = limits;
    budget.decodedSlots = 1;
    budget.gpuSlots = 1;
    MarkerImages images(budget, backend);
    assert(images.attach(1));
    const MarkerImageRequest first[]{a}, next[]{a, {b.key, 1}}, last[]{a, b, {c.key, 2}};
    auto job = images.frame(1, 1, first)->jobs.at(0);
    assert(images.decoded(job, Pixels(8)));
    auto promoted = images.frame(1, 2, next);
    assert(promoted->jobs.size() == 1 && promoted->jobs[0].key == b.key);
    assert(images.decoded(promoted->jobs[0], Pixels(8)));
    auto active = images.frame(1, 3, next)->slots[1].value();
    auto replace = images.frame(1, 4, last);
    assert(replace->slots[1] == active && replace->jobs.size() == 1);
    assert(images.decoded(replace->jobs[0], Pixels(8)));
    assert(images.complete(1, 3));
    auto waiting = images.frame(1, 5, last);
    assert(!waiting->slots[1] && !waiting->slots[2] && backend.live.contains(active));
    assert(images.complete(1, 4));
    auto done = images.frame(1, 6, last);
    assert(done->slots[2] && !backend.live.contains(active));
    assert(images.complete(1, 6) && images.detach(1));
}

void priorityUploadNeedsBothResidents() {
    for (bool bothPinned : {true, false}) {
        Backend backend;
        auto budget = limits;
        budget.gpuBytes = 16;
        budget.gpuSlots = 2;
        MarkerImages images(budget, backend);
        assert(images.attach(1));
        const MarkerImageRequest residents[]{a, b};
        const MarkerImageRequest visible[]{a, {{3, 1, 2, 2}, 1}, b};
        auto load = images.frame(1, 1, residents);
        assert(load->jobs.size() == 2);
        for (auto job : load->jobs) assert(images.decoded(job, Pixels(8)));
        assert(images.frame(1, 2, residents)->uploads == 2);
        assert(images.complete(1, 2));

        auto request = images.frame(1, 3, std::span(visible).first(bothPinned ? 3 : 2));
        assert(request->slots[0] && (!bothPinned || request->slots[2]));
        assert(request->jobs.size() == 1 && request->jobs[0].key == visible[1].key);
        assert(images.decoded(request->jobs[0], Pixels(16)));

        auto waiting = images.frame(1, 4, visible);
        assert(!waiting->uploads && waiting->jobs.empty() && backend.destroyed == 0);
        assert(!waiting->slots[0] && !waiting->slots[1] && !waiting->slots[2]);
        assert(images.complete(1, 3));
        auto ready = images.frame(1, 5, visible);
        assert(ready->uploads == 1 && ready->uploadBytes == 16 && ready->jobs.empty());
        assert(!ready->slots[0] && ready->slots[1] && !ready->slots[2]);
        assert(backend.destroyed == 2 && images.usage().gpuSlots == 1);
        assert(images.complete(1, 5) && images.detach(1));
    }
}
} // namespace

int main() {
    unchangedResidents();
    sharedArtwork();
    priorityAndQuotas();
    resolutionsAndBytes();
    revisionsAndFences();
    staleJobs();
    pressureAndEviction();
    limitsAndUploadFailure();
    priorityChangeWhileBusy();
    priorityUploadNeedsBothResidents();
}
