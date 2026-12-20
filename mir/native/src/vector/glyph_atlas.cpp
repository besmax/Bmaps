/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "glyph_atlas.hpp"

#include <stdexcept>

namespace mir::mvt {

MarkerImageRequest glyphRequest(std::uint32_t font, std::uint32_t glyph, int width, int height) {
    return {{(std::uint64_t(font) << 32) | glyph, 0, width, height}, 0};
}

GlyphAtlas::GlyphAtlas(GlyphPage& page, int width, int height, int cell)
    : GlyphAtlas(page, width, height, cell, cell) {}

GlyphAtlas::GlyphAtlas(GlyphPage& page, int width, int height, int cellWidth, int cellHeight)
    : page_(page), width_(width), height_(height), cellWidth_(cellWidth), cellHeight_(cellHeight) {
    if (cellWidth < 3 || cellHeight < 3 || width < cellWidth || height < cellHeight || width > 8192 || height > 8192)
        throw std::invalid_argument("Invalid glyph page");
    const int count = (width / cellWidth) * (height / cellHeight);
    free_.reserve(count);
    for (int i = count; i > 0; --i) free_.push_back(i - 1);
}

std::size_t GlyphAtlas::pageBytes() const {
    return std::size_t(width_) * height_ * 4;
}

std::optional<AtlasRegion> GlyphAtlas::region(MarkerImageSlot slot) const {
    const auto entry = regions_.find(slot);
    if (entry == regions_.end()) return {};
    return entry->second;
}

bool GlyphAtlas::upload(MarkerImageSlot slot, MarkerImageKey key, std::span<const std::uint8_t> rgba) {
    if (free_.empty() || key.width < 1 || key.height < 1 || key.width > cellWidth_ - 2 || key.height > cellHeight_ - 2 ||
        rgba.size() != std::size_t(key.width) * key.height * 4 || regions_.contains(slot)) return false;
    const int index = free_.back(), columns = width_ / cellWidth_;
    const AtlasRegion target{(index % columns) * cellWidth_ + 1, (index / columns) * cellHeight_ + 1,
                             key.width, key.height, width_, height_};
    if (!page_.clear({target.x - 1, target.y - 1, cellWidth_, cellHeight_, width_, height_})) return false;
    if (!page_.update(target, rgba)) return false;
    regions_.emplace(slot, target);
    free_.pop_back();
    return true;
}

void GlyphAtlas::destroy(MarkerImageSlot slot) {
    auto entry = regions_.find(slot);
    if (entry == regions_.end()) return;
    const auto& cell = entry->second;
    free_.push_back((cell.y / cellHeight_) * (width_ / cellWidth_) + cell.x / cellWidth_);
    regions_.erase(entry);
}
}
