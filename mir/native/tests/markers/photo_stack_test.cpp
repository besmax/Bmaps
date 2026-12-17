/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/photo_stack.hpp>

#include <cassert>
#include <cmath>

namespace {
using namespace mir;

PlacedSymbol parent{{}, {}, {150, 100}, 1, 0};
constexpr AtlasRegion atlas{4, 8, 40, 20, 64, 32};
const auto ready = [](SymbolArtwork, int) { return std::optional{PhotoTexture{{7, 42}, atlas}}; };
std::vector<StackPhoto> photos{{11, {42, 1}}, {22, {42, 1}}, {33, {52, 1}}};

void near(LocalPoint a, LocalPoint b) {
    assert(std::hypot(a.x - b.x, a.y - b.y) < 1e-8);
}

void boundedLoading() {
    PhotoStack stack;
    auto collection = photos;
    for (unsigned i = 3; i < 100000; ++i) collection.push_back({100 + i, {42, 1}});
    assert(stack.update(collection, false, 0, 0));
    int requests = 0;
    auto pending = [&](SymbolArtwork key, int pixels) -> std::optional<PhotoTexture> {
        assert(key.revision == 1 && pixels == 80);
        ++requests;
        return {};
    };
    auto initial = stack.sample(parent, 0, 80, pending).value();
    assert(initial.items.size() == PhotoStack::maxVisible && requests == 2);
    assert(initial.items.front().placeholder);
    assert(stack.select(22));
    std::swap(collection[1], collection.back());
    collection[0].artwork.revision = 2;
    collection.erase(collection.begin() + 2);
    assert(stack.update(collection, true, 5, 100));
    assert(stack.selected() == 22);
    // Only the removed photo and the old revision completed in the shared cache.
    auto late = [](SymbolArtwork key, int) -> std::optional<PhotoTexture> {
        if (key == SymbolArtwork{42, 1} || key.id == 52) return PhotoTexture{{7, 42}, atlas};
        return {};
    };
    auto current = stack.sample(parent, 55, 80, late).value();
    for (const auto& item : current.items) {
        assert(item.id != 33 && item.placeholder == (item.id == 11));
    }
    assert(!initial.items[1].texture && initial.items[1].clip.atlas().width == 1);
    assert((current.items[1].texture == MarkerImageSlot{7, 42}));
    assert(current.items[1].clip.atlas().width == 40);
    std::swap(collection[1], collection.back());
    assert(stack.update(collection, true, 56, 100));
    assert(stack.selected() == 22 && stack.sample(parent, 56, 80, late)->items[1].id == 22);
    std::swap(collection[1], collection.back());
    collection.pop_back();
    assert(stack.update(collection, true, 60, 10));
    assert(!stack.selected());
    assert(!stack.select(33));
}

void motionAndPicking() {
    PhotoStack stack;
    assert(stack.update(photos, false, 0, 0));
    auto closed = stack.sample(parent, 0, 40, ready).value();
    assert(closed.pick(parent.anchor) == 33);
    assert(stack.select(11));
    assert(stack.update(photos, true, 0, 100));
    auto mid = stack.sample(parent, 50, 40, ready).value();
    assert(std::hypot(mid.items[0].placed.anchor.x - closed.items[0].placed.anchor.x,
                      mid.items[0].placed.anchor.y - closed.items[0].placed.anchor.y) > 1);
    auto reordered = photos;
    std::reverse(reordered.begin(), reordered.end());
    assert(stack.update(reordered, false, 50, 100));
    assert(stack.selected() == 11);
    auto reversed = stack.sample(parent, 50, 40, ready).value();
    for (unsigned i = 0; i < 3; ++i) {
        near(reversed.items[i].placed.project({7, 9}), mid.items[2-i].placed.project({7, 9}));
    }
    auto moved = parent;
    moved.anchor = {8, -14};
    moved.symbol.pose = {2, 90, 1};
    moved.cosine = 0;
    moved.sine = 1;
    auto frame = stack.sample(moved, 100, 40, ready).value();
    auto local = stack.sample(parent, 100, 40, ready).value();
    for (unsigned i = 0; i < 3; ++i) {
        auto p = local.items[i].placed.project({4, -7});
        near(frame.items[i].placed.project({4, -7}),
             moved.project({p.x - parent.anchor.x, p.y - parent.anchor.y}));
    }
    auto settled = stack.sample(parent, 150, 40, ready).value();
    for (unsigned i = 0; i < 3; ++i)
        near(settled.items[i].placed.project({7, 9}), closed.items[i].placed.project({7, 9}));
    assert(settled.pick(parent.anchor) == 11 && closed.pick(parent.anchor) == 33);

    bool sawClippedOverlap = false;
    for (int y = -100; y < 100; ++y) {
        for (int x = -100; x < 100; ++x) {
            LocalPoint probe{x + .21, y + .37};
            std::optional<SymbolId> expected;
            for (const auto& item : frame.items) {
                // Invert the sampled transform and use the analytic circle independently.
                double dx = probe.x - item.placed.anchor.x, dy = probe.y - item.placed.anchor.y;
                double radius = item.clip.radius * moved.symbol.pose.scale;
                if (std::hypot(dx, dy) < radius) expected = item.id;
                else if (expected && item.placed.contains(probe)) sawClippedOverlap = true;
            }
            assert(frame.pick(probe) == expected);
            if (expected) {
                const auto box = frame.bounds.value();
                assert(probe.x >= box.left && probe.y >= box.top &&
                       probe.x <= box.right && probe.y <= box.bottom);
            }
        }
    }
    assert(sawClippedOverlap);
    assert(stack.update({}, false, 151, 0));
    auto empty = stack.sample(parent, 151, 40, ready).value();
    assert(!empty.bounds && !empty.pick(parent.anchor));
}

void invalidUpdateIsAtomic() {
    PhotoStack stack;
    assert(stack.update(photos, false, 10, 0));
    auto hidden = parent;
    hidden.symbol.pose.alpha = .49 / 255;
    assert(stack.sample(hidden, 10, 32, ready)->items.empty());
    hidden.symbol.pose = {1e-12, 0, 1};
    assert(!stack.sample(hidden, 10, 32, ready)->pick(parent.anchor));
    auto duplicate = photos;
    duplicate[2].id = 11;
    assert(!stack.update(duplicate, true, 12, 4));
    assert(!stack.update({}, false, 9, 0));
    assert(!stack.update({}, false, 10, -1));
    assert(!stack.sample(parent, 10, 0, ready));
    assert(stack.sample(parent, 10, 32, ready)->pick(parent.anchor) == 33);
}
}

int main() {
    boundedLoading();
    motionAndPicking();
    invalidUpdateIsAtomic();
}
