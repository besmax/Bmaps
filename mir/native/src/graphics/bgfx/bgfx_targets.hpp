/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "bgfx_raster.hpp"

namespace mir::raster {

// Reuse in command-stream order. No asynchronous destruction until shutdown.
// Static partitions bound combined raster and intermediate storage to 192 MiB.
struct Targets {
    struct Entry {
        bgfx::FrameBufferHandle handle = BGFX_INVALID_HANDLE;
        uint16_t width = 0, height = 0;
    };
    std::array<Entry, 32> entries{};
    size_t bytes = 0;

    int acquire(uint16_t w, uint16_t h, uint32_t& used, Entry& result) {
        const auto limit = bgfx::getCaps()->limits.maxTextureSize;
        if (w > limit || h > limit) return MIR_BGFX_LIMIT;
        int best = -1;
        for (int i = 0; i < int(entries.size()); ++i) {
            if (used & (1u << i)) continue;
            const auto& e = entries[i];
            if (e.width >= w && e.height >= h &&
                (best < 0 || uint32_t(e.width)*e.height < uint32_t(entries[best].width)*entries[best].height))
                best = i;
        }
        if (best < 0) {
            for (int i = 0; i < int(entries.size()); ++i)
                if (!entries[i].width) { best = i; break; }
            if (best < 0) return MIR_BGFX_LIMIT;
            w = uint16_t(std::min<uint32_t>(limit, (w + 63u) & ~63u));
            h = uint16_t(std::min<uint32_t>(limit, (h + 63u) & ~63u));
            const size_t cost = size_t(w) * h * 4;
            if (bytes + cost > 64 * 1024 * 1024) return MIR_BGFX_LIMIT;
            auto handle = bgfx::createFrameBuffer(w, h, bgfx::TextureFormat::RGBA8,
                                                    BGFX_TEXTURE_RT | samplerFlags);
            if (!bgfx::isValid(handle)) return MIR_BGFX_RESOURCES;
            entries[best] = {handle, w, h};
            bytes += cost;
        }
        used |= 1u << best;
        result = entries[best];
        return MIR_BGFX_OK;
    }

    void clear() {
        for (auto& e : entries) if (bgfx::isValid(e.handle)) bgfx::destroy(e.handle);
        *this = {};
    }
};

} // namespace mir::raster
