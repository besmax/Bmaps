/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

namespace {

struct Pass {
    mir_bgfx_group range{};
    int parent = -1;
    mir_bgfx_clip clip{};
    mir::raster::Targets::Entry target;
};

mir_bgfx_clip extent(const mir_raster_quad* draws, mir_bgfx_group range, mir_bgfx_clip clip) {
    if (!range.opacity) return {};
    float left = clip.x + clip.width, top = clip.y + clip.height;
    float right = clip.x, bottom = clip.y;
    for (auto i = range.first; i < range.end; ++i) {
        const auto& q = draws[i];
        for (int j = 0; j < 8; j += 2) {
            left = std::min(left, q.xy[j]);
            right = std::max(right, q.xy[j]);
            top = std::min(top, q.xy[j+1]);
            bottom = std::max(bottom, q.xy[j+1]);
        }
    }
    const int x = int(std::floor(std::max(float(clip.x), left)));
    const int y = int(std::floor(std::max(float(clip.y), top)));
    const int w = int(std::ceil(std::min(float(clip.x + clip.width), right))) - x;
    const int h = int(std::ceil(std::min(float(clip.y + clip.height), bottom))) - y;
    return w > 0 && h > 0 ? mir_bgfx_clip{x, y, w, h} : mir_bgfx_clip{};
}

bool validCoverage(const mir_raster_quad& q) {
    constexpr float full[]{0,0,1,0,1,1,0,1};
    const auto& v = q.xy;
    for (float x : v) if (x != std::floor(x)) return false;
    return v[0] == v[6] && v[1] == v[3] && v[2] == v[4] && v[5] == v[7] &&
           v[0] < v[2] && v[1] < v[5] && std::equal(full, full+8, q.uv);
}

mir_raster_quad surface(const Pass& pass) {
    const auto c = pass.clip;
    const float l = c.x, t = c.y, r = l + c.width, b = t + c.height;
    const float u = float(c.width) / pass.target.width;
    const float v = float(c.height) / pass.target.height;
    const bool flip = bgfx::getCaps()->originBottomLeft;
    const float start = flip ? 1.f : 0.f, end = flip ? 1.f - v : v;
    return {0, {l,t,r,t,r,b,l,b}, {0,start,u,start,u,end,0,end}, uint8_t(pass.range.opacity)};
}

} // namespace

int mir_bgfx_composed_frame(uint64_t owner, const mir_bgfx_plan* plan,
                            const mir_raster_quad* draws, size_t count, uint64_t atlas,
                            const mir_bgfx_group* groups, size_t n, int paired) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!plan || (count && !draws) || (n && !groups) || (paired != 0 && paired != 1)) return MIR_BGFX_INVALID;
    if (int status = renderer.checkPrimary(plan->generation)) return status;
    auto& window = renderer.windows.front();
    if (int status = validate(window, *plan)) return status;
    if (n > 8 || count > 10000) return MIR_BGFX_LIMIT;
    const int panes = 1 + paired;
    auto pane = window;
    if (paired) {
        if (plan->clip.width != window.width || plan->clip.height != window.height) return MIR_BGFX_INVALID;
        if (pane.width > pane.height) pane.width /= 2;
        else pane.height /= 2;
        if (!pane.width || !pane.height) return MIR_BGFX_INVALID;
    }
    const auto& slots = renderer.raster.slots;
    const auto& resources = renderer.resources;
    const auto& limits = bgfx::getCaps()->limits;
    const uint32_t calls = uint32_t(count + n) * panes;
    const uint32_t vertices = calls * 6;
    if (calls + count + n*panes > limits.maxDrawCalls || MIR_BGFX_MAX_WINDOWS + 1 + panes*(n+1) > limits.maxViews ||
        bgfx::getAvailTransientVertexBuffer(vertices, resources.layout) < vertices) return MIR_BGFX_LIMIT;
    for (size_t i = 0; i < count; ++i) {
        if (int status = renderer.raster.validateQuad(draws[i])) return status;
        const auto slot = draws[i].slot;
        if (((atlas >> slot) & 1u) && (slots[slot].width % 2 || slots[slot].height % 2)) return MIR_BGFX_INVALID;
    }
    const auto clip = paired ? mir_bgfx_clip{0, 0, pane.width, pane.height} : plan->clip;
    Pass passes[2][9]{};
    for (size_t i = 0; i < n; ++i) {
        const auto g = groups[i];
        if (g.first > g.end || g.end > count || g.opacity > 255 || g.blend > 4 || g.mask > 1 ||
            (i && groups[i-1].first > g.first)) return MIR_BGFX_INVALID;
        auto& pass = passes[0][i];
        pass.range = g;
        if (g.blend >= 3) {
            if (n != 2 || groups[0].blend != 3 || groups[1].blend != 4 ||
                groups[0].opacity + groups[1].opacity != 255 || g.mask ||
                groups[0].first != 0 || groups[0].end != groups[1].first) return MIR_BGFX_INVALID;
            pass.clip = {0, 0, pane.width, pane.height};
        } else if (g.mask) {
            if (g.first == g.end || !validCoverage(draws[g.end-1]) ||
                ((atlas >> draws[g.end-1].slot) & 1u)) return MIR_BGFX_INVALID;
            auto mask = g;
            mask.first = g.end - 1;
            pass.clip = extent(draws, mask, clip);
        } else pass.clip = extent(draws, g, clip);
        for (int j = int(i)-1; j >= 0; --j) {
            if (groups[j].end <= g.first) continue;
            if (groups[j].end - groups[j].mask < g.end) return MIR_BGFX_INVALID;
            pass.parent = j;
            if (!passes[0][j].clip.width) pass.clip = {};
            break;
        }
        passes[1][i] = pass;
    }
    uint32_t used = 0;
    for (int p = 0; p < panes; ++p) {
        passes[p][n].range.end = uint32_t(count);
        for (size_t i = 0; i < n; ++i) {
            auto& pass = passes[p][i];
            if (!pass.clip.width) continue;
            if (int status = renderer.targets.acquire(pass.clip.width, pass.clip.height, used, pass.target))
                return status;
        }
    }
    bgfx::TransientVertexBuffer buffer;
    if (vertices) bgfx::allocTransientVertexBuffer(&buffer, vertices, resources.layout);
    bgfx::ViewId view = MIR_BGFX_MAX_WINDOWS;
    if (paired && (pane.width*2+1 == window.width || pane.height*2+1 == window.height)) {
        configureView(view, window, plan->clip);
        bgfx::touch(view++);
    }
    uint32_t written = 0, indexed = 0;
    for (int p = 0; p < panes; ++p) {
        auto* list = passes[p];
        for (int step = int(n)-1; step >= -1; --step) {
            const bool root = step < 0;
            const auto& pass = list[root ? n : step];
            if (!root && !pass.clip.width) continue;
            auto dest = pane;
            if (root) {
                const int x = p*(window.width-pane.width), y = p*(window.height-pane.height);
                configureView(view, window, {clip.x+x, clip.y+y, clip.width, clip.height});
                bgfx::setViewRect(view, x, y, pane.width, pane.height);
            } else {
                dest.width = pass.clip.width;
                dest.height = pass.clip.height;
                dest.target = pass.target.handle;
                configureView(view, dest, {0,0,dest.width,dest.height});
                bgfx::setViewClear(view, BGFX_CLEAR_COLOR, 0);
            }
            bgfx::touch(view);
            auto emit = [&](mir_raster_quad q, bgfx::TextureHandle texture, bool page, uint32_t mode) {
                for (int k = 0; k < 8; k += 2) {
                    q.xy[k] -= pass.clip.x;
                    q.xy[k+1] -= pass.clip.y;
                }
                const auto data = page ? mir::raster::vertices(q, dest.width, dest.height,
                    slots[q.slot].width, slots[q.slot].height) : mir::raster::vertices(q, dest.width, dest.height);
                std::memcpy(buffer.data + written*sizeof(mir::reference::Vertex), data.data(), sizeof(data));
                auto submit = [&](uint64_t state) {
                    bgfx::setVertexBuffer(0, &buffer, written, 6);
                    bgfx::setTexture(0, resources.sampler, texture);
                    bgfx::setState(state);
                    bgfx::submit(view, resources.program);
                };
                constexpr auto rgba = BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A;
                if (mode == 1) {
                    // Preserve Da while accumulating S*D + D*(1-Sa), then add S*(1-Da).
                    submit(BGFX_STATE_WRITE_RGB |
                           BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_DST_COLOR, BGFX_STATE_BLEND_INV_SRC_ALPHA));
                    submit(rgba | BGFX_STATE_BLEND_FUNC_SEPARATE(BGFX_STATE_BLEND_INV_DST_ALPHA,
                        BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_INV_SRC_ALPHA));
                } else if (mode == 2) {
                    submit(rgba | BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_INV_SRC_COLOR));
                } else if (mode == 3) {
                    submit(rgba);
                } else if (mode == 4) {
                    submit(rgba | BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_ONE));
                } else if (mode == 5) {
                    submit(rgba | BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_ZERO, BGFX_STATE_BLEND_SRC_ALPHA));
                } else submit(mir::raster::drawState);
                written += 6;
            };
            size_t child = 0;
            for (auto i = pass.range.first; i < pass.range.end;) {
                while (child < n && list[child].parent != step) ++child;
                if (child < n && list[child].range.first == i) {
                    const auto& layer = list[child++];
                    if (layer.clip.width) emit(surface(layer), bgfx::getTexture(layer.target.handle), false, layer.range.blend);
                    i = layer.range.end;
                    continue;
                }
                const auto& q = draws[i++];
                const bool page = (atlas >> q.slot) & 1u;
                const auto tile = (root || pass.range.blend >= 3) && !page && p == paired ? indexedPlacement(q, pane) : std::nullopt;
                const bool split = !paired && window.indexedSplit;
                if (!tile || split) emit(q, slots[q.slot].handle, page,
                    pass.range.mask && i == pass.range.end ? 5 : 0);
                if (tile) {
                    if (split) {
                        auto right = clip;
                        right.x = std::max(clip.x, window.width/2);
                        right.width -= right.x - clip.x;
                        if (!overlaps(q, right)) continue;
                        bgfx::setScissor(right.x, right.y, right.width, right.height);
                    }
                    renderer.indexed.slots[q.slot].buffer->submit(view, resources, *tile, pane.width, pane.height);
                    ++indexed;
                }
            }
            ++view;
        }
    }
    record(window, *plan);
    renderer.finishFrame(indexed, written/6);
    return MIR_BGFX_OK;
}
