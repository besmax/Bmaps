/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/marker_clip.hpp>
#include <mir/markers/marker_images.hpp>

namespace mir::mvt {

/// Font instance IDs include face, variation, raster size and rendering mode.
MarkerImageRequest glyphRequest(std::uint32_t font, std::uint32_t glyph, int width, int height);

struct GlyphPage {
    virtual ~GlyphPage() = default;
    /// Clear a free cell, including its gutter, before uploading a new mask.
    virtual bool clear(AtlasRegion cell) = 0;
    /// Copy the tightly packed RGBA8 glyph before returning. Sampling must
    /// clamp to the region's texel centers when a smaller glyph replaces it.
    virtual bool update(AtlasRegion region, std::span<const std::uint8_t> pixels) = 0;
};

/// One preallocated page. Charge pageBytes once against shared GPU memory.
/// MarkerImages controls uploads and delays destroy until the last frame retires.
class GlyphAtlas final : public MarkerImageBackend {
public:
    GlyphAtlas(GlyphPage& page, int width, int height, int cell);
    GlyphAtlas(GlyphPage& page, int width, int height, int cellWidth, int cellHeight);
    std::size_t cellCount() const { return free_.size() + regions_.size(); }
    std::size_t pageBytes() const;
    std::optional<AtlasRegion> region(MarkerImageSlot slot) const;
    bool upload(MarkerImageSlot slot, MarkerImageKey key, std::span<const std::uint8_t> rgba) override;
    void destroy(MarkerImageSlot slot) override;

private:
    GlyphPage& page_;
    int width_, height_, cellWidth_, cellHeight_;
    std::vector<int> free_;
    std::map<MarkerImageSlot, AtlasRegion> regions_;
};
}
