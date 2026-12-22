/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <bit>

namespace {

int terrainFrame(uint64_t owner, const mir_bgfx_plan* plan, const mir_raster_quad* draws, size_t count,
                 uint64_t atlas, const int32_t* words, size_t size, size_t header, uint32_t clear) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!plan || !draws || !count || size < header+21 || (size-header)%21) return MIR_BGFX_INVALID;
    if (int status = renderer.checkPrimary(plan->generation)) return status;
    auto& window = renderer.windows.front();
    if (int status = validate(window, *plan)) return status;
    if (words[3] != window.width || words[4] != window.height ||
        plan->clip.width != window.width || plan->clip.height != window.height) return MIR_BGFX_INVALID;
    const auto view = mir::Perspective::make(plan->camera, words[3], words[4], words[2]);
    if (!view) return MIR_BGFX_INVALID;
    if (count > 10000 || (size-header)/7 > 49152) return MIR_BGFX_LIMIT;
    const size_t split = header == 7 ? size_t(words[6]) : count;
    if (split == 0 || split > count) return MIR_BGFX_INVALID;
    if (split < count && bgfx::getCaps()->limits.maxViews < 2) return MIR_BGFX_LIMIT;
    const auto& slots = renderer.raster.slots;
    for (size_t i = 0; i < count; ++i) {
        if (int status = renderer.raster.validateQuad(draws[i])) return status;
        const auto slot = draws[i].slot;
        if ((atlas >> slot & 1u) && (slots[slot].width%2 || slots[slot].height%2)) return MIR_BGFX_INVALID;
    }
    const auto vertices = uint32_t((size-header)/7);
    const auto at = [&](uint32_t i) { return words + header + i*7; };
    const auto value = [](int32_t bits) { return std::bit_cast<float>(bits); };
    const auto shadow = [&](uint32_t i) { return (uint32_t(at(i)[6]) >> 24) < 255; };
    const auto sameBatch = [&](uint32_t i, uint32_t j) {
        return draws[at(i)[0]].slot == draws[at(j)[0]].slot && shadow(i) == shadow(j);
    };
    uint32_t batches = 0;
    for (uint32_t i = 0; i < vertices; ++i) {
        const auto p = at(i);
        if (size_t(p[0]) >= split || (i%3 && p[0] != at(i-1)[0])) return MIR_BGFX_INVALID;
        if (i%3 && shadow(i) != shadow(i-1)) return MIR_BGFX_INVALID;
        if (!i || !sameBatch(i,i-1)) ++batches;
        for (int j = 1; j <= 3; ++j) if (!(std::abs(value(p[j])) <= 16777216)) return MIR_BGFX_INVALID;
        for (int j = 4; j <= 5; ++j) if (!(value(p[j]) >= 0 && value(p[j]) <= 1)) return MIR_BGFX_INVALID;
    }
    for (size_t i = split; i < count; ++i) {
        if (i == split || draws[i].slot != draws[i-1].slot) ++batches;
    }
    const auto total = vertices + uint32_t(count - split)*6;
    const auto& resources = renderer.resources;
    if (batches > bgfx::getCaps()->limits.maxDrawCalls ||
        bgfx::getAvailTransientVertexBuffer(total, resources.layout) < total) return MIR_BGFX_LIMIT;
    bgfx::TransientVertexBuffer buffer;
    bgfx::allocTransientVertexBuffer(&buffer, total, resources.layout);
    configureView(0, window, plan->clip);
    bgfx::setViewClear(0, BGFX_CLEAR_COLOR | BGFX_CLEAR_DEPTH, clear, 1.f);
    const auto matrix = view->clipTransform(bgfx::getCaps()->homogeneousDepth);
    bgfx::setViewTransform(0, nullptr, matrix.data());
    uint32_t start = 0;
    for (uint32_t i = 0; i < vertices; ++i) {
        const auto p = at(i);
        const auto& draw = draws[p[0]];
        const auto slot = draw.slot;
        const auto channel = [&](int shift) { return uint8_t(((uint32_t(p[6]) >> shift & 255)*draw.opacity+127)/255); };
        mir::reference::Vertex vertex{value(p[1])*2/window.width-1, 1-value(p[2])*2/window.height,
            value(p[3])*2/window.height + (shadow(i) ? .0002f : 0.f), value(p[4]), value(p[5]), channel(16), channel(8), channel(0), channel(24)};
        if (atlas >> slot & 1u) {
            vertex.scale = -1;
            vertex.minU = .5f / slots[slot].width;
            vertex.minV = .5f / slots[slot].height;
        }
        std::memcpy(buffer.data+i*sizeof(vertex), &vertex, sizeof(vertex));
        if (i+1 < vertices && sameBatch(i,i+1)) continue;
        bgfx::setVertexBuffer(0, &buffer, start, i+1-start);
        start = i+1;
        bgfx::setTexture(0, resources.sampler, slots[slot].handle);
        // Lift the silhouette by a fraction of a pixel and leave receiver depth intact.
        const auto depth = shadow(i) ? 0 : BGFX_STATE_WRITE_Z;
        bgfx::setState(mir::raster::drawState | depth | BGFX_STATE_DEPTH_TEST_LEQUAL);
        bgfx::submit(0, resources.program);
    }
    if (split < count) {
        configureView(1, window, plan->clip);
        bgfx::setViewClear(1, BGFX_CLEAR_NONE);
        uint32_t first = vertices;
        for (size_t i = split; i < count; ++i) {
            const auto& draw = draws[i];
            const auto& texture = slots[draw.slot];
            const auto data = (atlas >> draw.slot & 1u)
                ? mir::raster::vertices(draw, window.width, window.height, texture.width, texture.height)
                : mir::raster::vertices(draw, window.width, window.height);
            const auto offset = vertices + uint32_t(i - split)*6;
            std::memcpy(buffer.data + offset*sizeof(mir::reference::Vertex), data.data(), sizeof(data));
            if (i+1 < count && draws[i+1].slot == draw.slot) continue;
            bgfx::setVertexBuffer(0, &buffer, first, offset+6-first);
            first = offset+6;
            bgfx::setTexture(0, resources.sampler, texture.handle);
            bgfx::setState(mir::raster::drawState);
            bgfx::submit(1, resources.program);
        }
    }
    record(window, *plan);
    renderer.finishFrame(0, batches);
    return MIR_BGFX_OK;
}

} // namespace
