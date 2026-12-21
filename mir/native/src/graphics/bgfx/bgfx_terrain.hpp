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
                 uint64_t atlas, const int32_t* words, size_t size) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!plan || !draws || !count || size < 26 || (size-5)%21 || words[1] != 1) return MIR_BGFX_INVALID;
    if (int status = renderer.checkPrimary(plan->generation)) return status;
    auto& window = renderer.windows.front();
    if (int status = validate(window, *plan)) return status;
    if (words[3] != window.width || words[4] != window.height ||
        plan->clip.width != window.width || plan->clip.height != window.height) return MIR_BGFX_INVALID;
    const auto view = mir::Perspective::make(plan->camera, words[3], words[4], words[2]);
    if (!view) return MIR_BGFX_INVALID;
    if (count > 10000 || (size-5)/7 > 49152) return MIR_BGFX_LIMIT;
    const auto& slots = renderer.raster.slots;
    for (size_t i = 0; i < count; ++i) {
        if (int status = renderer.raster.validateQuad(draws[i])) return status;
        const auto slot = draws[i].slot;
        if ((atlas >> slot & 1u) && (slots[slot].width%2 || slots[slot].height%2)) return MIR_BGFX_INVALID;
    }
    const auto vertices = uint32_t((size-5)/7);
    const auto at = [&](uint32_t i) { return words + 5 + i*7; };
    const auto value = [](int32_t bits) { return std::bit_cast<float>(bits); };
    uint32_t batches = 0;
    for (uint32_t i = 0; i < vertices; ++i) {
        const auto p = at(i);
        if (size_t(p[0]) >= count || (i%3 && p[0] != at(i-1)[0])) return MIR_BGFX_INVALID;
        if (!i || draws[p[0]].slot != draws[at(i-1)[0]].slot) ++batches;
        for (int j = 1; j <= 3; ++j) if (!(std::abs(value(p[j])) <= 16777216)) return MIR_BGFX_INVALID;
        for (int j = 4; j <= 5; ++j) if (!(value(p[j]) >= 0 && value(p[j]) <= 1)) return MIR_BGFX_INVALID;
    }
    const auto& resources = renderer.resources;
    if (batches > bgfx::getCaps()->limits.maxDrawCalls ||
        bgfx::getAvailTransientVertexBuffer(vertices, resources.layout) < vertices) return MIR_BGFX_LIMIT;
    bgfx::TransientVertexBuffer buffer;
    bgfx::allocTransientVertexBuffer(&buffer, vertices, resources.layout);
    configureView(0, window, plan->clip);
    bgfx::setViewClear(0, BGFX_CLEAR_COLOR | BGFX_CLEAR_DEPTH, 0x112233ff, 1.f);
    const auto matrix = view->clipTransform(bgfx::getCaps()->homogeneousDepth);
    bgfx::setViewTransform(0, nullptr, matrix.data());
    uint32_t start = 0;
    for (uint32_t i = 0; i < vertices; ++i) {
        const auto p = at(i);
        const auto& draw = draws[p[0]];
        const auto slot = draw.slot;
        const auto channel = [&](int shift) { return uint8_t(((uint32_t(p[6]) >> shift & 255)*draw.opacity+127)/255); };
        mir::reference::Vertex vertex{value(p[1])*2/window.width-1, 1-value(p[2])*2/window.height,
            value(p[3])*2/window.height, value(p[4]), value(p[5]), channel(16), channel(8), channel(0), channel(24)};
        if (atlas >> slot & 1u) {
            vertex.scale = -1;
            vertex.minU = .5f / slots[slot].width;
            vertex.minV = .5f / slots[slot].height;
        }
        std::memcpy(buffer.data+i*sizeof(vertex), &vertex, sizeof(vertex));
        if (i+1 < vertices && draws[at(i+1)[0]].slot == slot) continue;
        bgfx::setVertexBuffer(0, &buffer, start, i+1-start);
        start = i+1;
        bgfx::setTexture(0, resources.sampler, slots[slot].handle);
        bgfx::setState(mir::raster::drawState | BGFX_STATE_WRITE_Z | BGFX_STATE_DEPTH_TEST_LEQUAL);
        bgfx::submit(0, resources.program);
    }
    record(window, *plan);
    renderer.finishFrame(0, batches);
    return MIR_BGFX_OK;
}

} // namespace
