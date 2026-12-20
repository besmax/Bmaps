/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/glyph_atlas.hpp"

#include <cassert>

using namespace mir;
using namespace mir::mvt;

struct Page : GlyphPage {
    int writes{};
    int clears{};
    bool clear(AtlasRegion cell) override {
        assert(cell.valid() && cell.width == 4 && cell.height == 4);
        ++clears;
        return true;
    }
    bool update(AtlasRegion region, std::span<const std::uint8_t> pixels) override {
        assert(region.valid() && region.width == 2 && region.height == 2);
        assert(pixels.size() == 16);
        ++writes;
        return true;
    }
};

int main() {
    Page page;
    GlyphAtlas atlas(page, 4, 4, 4);
    assert(atlas.pageBytes() == 64);
    MarkerImages images({64, 4, 64, 1, 4, 1, 16}, atlas);
    assert(images.attach(7));
    const auto a = glyphRequest(3, 5, 2, 2);
    const auto b = glyphRequest(4, 5, 2, 2);
    assert(a.key != b.key);
    const MarkerImageRequest first[]{a, a};
    const MarkerImageRequest second[]{b};
    const auto jobs = images.frame(7, 1, first)->jobs;
    assert(jobs.size() == 1 && images.decoded(jobs.front(), std::vector<std::uint8_t>(16, 255)));
    const auto ready = images.frame(7, 2, first).value();
    assert(ready.slots[0] && ready.slots[0] == ready.slots[1]);
    const auto old = ready.slots[0].value();
    assert(atlas.region(old)->x == 1 && atlas.region(old)->y == 1);
    assert(images.frame(7, 3, first)->reusedBindings && page.writes == 1);
    const auto next = images.frame(7, 4, second).value();
    assert(next.jobs.size() == 1);
    assert(images.decoded(next.jobs.front(), std::vector<std::uint8_t>(16, 125)));
    assert(!images.frame(7, 5, second)->slots[0] && page.writes == 1 && atlas.region(old));
    assert(images.complete(7, 5));
    const auto replacement = images.frame(7, 6, second)->slots.front();
    assert(replacement && replacement != old && page.writes == 2 && !atlas.region(old));
    assert(images.detach(7) && atlas.region(*replacement));
    assert(images.complete(7, 6) && !atlas.region(*replacement));
    assert(page.clears == 2);
    GlyphAtlas wide(page, 1024, 512, 256, 32);
    assert(wide.cellCount() == 64);
    assert(!atlas.upload({8, 1}, {9, 0, 3, 2}, std::vector<std::uint8_t>(24)));
    assert(!atlas.upload({8, 2}, a.key, {}));
}
