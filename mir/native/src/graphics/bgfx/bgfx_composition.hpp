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

struct Shadow {
    Pass horizontal, output;
};

mir_bgfx_clip expanded(mir_bgfx_clip c, int x, int y) {
    return {c.x-x, c.y-y, c.width+2*x, c.height+2*y};
}

mir_bgfx_clip intersect(mir_bgfx_clip a, mir_bgfx_clip b) {
    const int x = std::max(a.x,b.x), y = std::max(a.y,b.y);
    const int w = std::min(a.x+a.width,b.x+b.width)-x;
    const int h = std::min(a.y+a.height,b.y+b.height)-y;
    return w > 0 && h > 0 ? mir_bgfx_clip{x,y,w,h} : mir_bgfx_clip{};
}

using Parameters = std::array<float, 12>;

struct BlurSample {
    mir_raster_quad quad;
    Parameters params;
};

BlurSample sample(const Pass& pass, const int32_t* effect, bool vertical) {
    auto q = surface(pass);
    const int radius = effect[1];
    const float du = 1.f/pass.target.width;
    const float dv = (bgfx::getCaps()->originBottomLeft ? -1.f : 1.f)/pass.target.height;
    const uint32_t color = vertical ? uint32_t(effect[2]) : UINT32_MAX;
    const float alpha = float(color >> 24)/255;
    const auto channel = [&](int shift) { return alpha * float((color >> shift) & 255)/255; };
    const float v0 = std::min(q.uv[1],q.uv[5]), v1 = std::max(q.uv[1],q.uv[5]);
    Parameters params{vertical ? 0.f : du, vertical ? dv : 0.f, float(radius), 0.f,
                      0.f,v0,q.uv[2],v1, channel(16),channel(8),channel(0),alpha};
    for (int j = 0; j < 8; j += 2) {
        const int offset = (vertical ? j < 4 : j == 0 || j == 6) ? -radius : radius;
        if (vertical) {
            q.xy[j] += effect[3];
            q.xy[j+1] += effect[4]+offset;
            q.uv[j+1] += offset*dv;
        } else {
            q.xy[j] += offset;
            q.uv[j] += offset*du;
        }
    }
    q.opacity = 255;
    return {q,params};
}

int composed(uint64_t owner, const mir_bgfx_plan* plan,
                            const mir_raster_quad* draws, size_t count, uint64_t atlas,
                            const mir_bgfx_group* groups, size_t n, int paired, const int32_t* effect) {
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
    const bool comparison = effect && effect[0] == -2;
    const bool relief = effect && effect[0] == -3;
    Parameters light{};
    if (relief) {
        constexpr float radians = 3.14159265358979323846f/180000.f;
        const float azimuth = effect[1]*radians, altitude = effect[2]*radians;
        light = {std::sin(azimuth)*std::cos(altitude), -std::cos(azimuth)*std::cos(altitude),
                 std::sin(altitude), 2.f, effect[3]/1000.f};
    }
    const bool shadow = effect && effect[0] == -1;
    auto& resources = renderer.resources;
    if (effect && !resources.prepareEffect()) return MIR_BGFX_RESOURCES;
    renderer.targets.resize(window.width, window.height);
    const auto& limits = bgfx::getCaps()->limits;
    const uint32_t calls = uint32_t(count + n + (shadow ? 3 : 0)) * panes;
    const uint32_t vertices = calls * 6;
    if (calls + count + n*panes > limits.maxDrawCalls || MIR_BGFX_MAX_WINDOWS + 1 + panes*(n+1+(shadow ? 2 : 0)) > limits.maxViews ||
        bgfx::getAvailTransientVertexBuffer(vertices, resources.layout) < vertices) return MIR_BGFX_LIMIT;
    for (size_t i = 0; i < count; ++i) {
        if (int status = renderer.raster.validateQuad(draws[i])) return status;
        const auto slot = draws[i].slot;
        if (relief && i >= groups[0].first && i < groups[0].end && ((atlas >> slot) & 1u))
            return MIR_BGFX_INVALID;
        if (((atlas >> slot) & 1u) && (slots[slot].width % 2 || slots[slot].height % 2)) return MIR_BGFX_INVALID;
    }
    const auto clip = paired ? mir_bgfx_clip{0, 0, pane.width, pane.height} : plan->clip;
    Pass passes[2][9]{};
    Shadow shadows[2]{};
    const int padX = shadow ? effect[1]+std::abs(effect[3]) : 0;
    const int padY = shadow ? effect[1]+std::abs(effect[4]) : 0;
    const auto sourceArea = expanded(clip, padX, padY);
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
            if (comparison) {
                if (effect[1] > pane.width || effect[2] > pane.height) return MIR_BGFX_INVALID;
                pass.range.opacity = 255;
                pass.range.blend = 3;
            }
            pass.clip = {0, 0, pane.width, pane.height};
        } else if (g.mask) {
            if (g.first == g.end || !validCoverage(draws[g.end-1]) ||
                ((atlas >> draws[g.end-1].slot) & 1u)) return MIR_BGFX_INVALID;
            auto mask = g;
            mask.first = g.end - 1;
            pass.clip = extent(draws, mask, sourceArea);
        } else pass.clip = extent(draws, g, sourceArea);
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
    auto allocate = [&](mir::raster::Targets& pool, bool estimate) -> int {
        used = 0;
        auto reserve = [&](Pass& pass) -> int {
            if (pass.clip.width > UINT16_MAX || pass.clip.height > UINT16_MAX) return MIR_BGFX_LIMIT;
            return pool.acquire(pass.clip.width, pass.clip.height, used, pass.target, estimate);
        };
        for (int p = 0; p < panes; ++p) {
            passes[p][n].range.end = uint32_t(count);
            for (size_t i = 0; i < n; ++i) {
                auto& pass = passes[p][i];
                if (!pass.clip.width) continue;
                if (shadow) {
                    auto& blur = shadows[p];
                    blur.horizontal.clip = expanded(pass.clip, effect[1], 0);
                    blur.output.clip = intersect(expanded(pass.clip, padX, padY), clip);
                    if (!blur.output.clip.width) { pass.clip = {}; continue; }
                    if (int status = reserve(blur.horizontal)) return status;
                    if (int status = reserve(blur.output)) return status;
                }
                if (int status = reserve(pass)) return status;
            }
        }
        return MIR_BGFX_OK;
    };
    auto forecast = renderer.targets;
    if (int status = allocate(forecast, true)) return status;
    if (int status = allocate(renderer.targets, false)) {
        uint32_t previous = 0;
        for (size_t i = 0; i < forecast.entries.size(); ++i)
            if (bgfx::isValid(forecast.entries[i].handle)) previous |= 1u << i;
        renderer.targets.trim(previous);
        return status;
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
            auto origin = pass.clip;
            auto bind = [&](const Pass& target) {
                origin = target.clip;
                dest.width = origin.width;
                dest.height = origin.height;
                dest.target = target.target.handle;
                configureView(view, dest, {0,0,dest.width,dest.height});
                bgfx::setViewClear(view, BGFX_CLEAR_COLOR, 0);
            };
            if (root) {
                const int x = p*(window.width-pane.width), y = p*(window.height-pane.height);
                configureView(view, window, {clip.x+x, clip.y+y, clip.width, clip.height});
                bgfx::setViewRect(view, x, y, pane.width, pane.height);
            } else bind(pass);
            bgfx::touch(view);
            auto emit = [&](mir_raster_quad q, bgfx::TextureHandle texture, bool page, uint32_t mode,
                            const Parameters* params = nullptr) {
                for (int k = 0; k < 8; k += 2) {
                    q.xy[k] -= origin.x;
                    q.xy[k+1] -= origin.y;
                }
                const auto data = page ? mir::raster::vertices(q, dest.width, dest.height,
                    slots[q.slot].width, slots[q.slot].height) : mir::raster::vertices(q, dest.width, dest.height);
                std::memcpy(buffer.data + written*sizeof(mir::reference::Vertex), data.data(), sizeof(data));
                auto submit = [&](uint64_t state) {
                    bgfx::setVertexBuffer(0, &buffer, written, 6);
                    bgfx::setTexture(0, resources.sampler, texture);
                    bgfx::setState(state);
                    if (params) bgfx::setUniform(resources.parameters, params->data(), 3);
                    bgfx::submit(view, params ? resources.effect : resources.program);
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
            for (auto i = pass.range.first;;) {
                while (child < n && list[child].parent != step) ++child;
                if (child < n && list[child].range.first == i) {
                    const auto& layer = list[child++];
                    if (layer.clip.width) {
                        auto quad = surface(layer);
                        const auto image = bgfx::getTexture(layer.target.handle);
                        if (comparison && child == 2) {
                            const Parameters lens{
                                float(effect[1]), float(effect[2]), float(effect[3]), 1.f,
                                float(layer.target.width), float(layer.target.height),
                                bgfx::getCaps()->originBottomLeft ? 1.f : 0.f, 1000.f/effect[4],
                                float(pane.width), float(pane.height), 0.f, 0.f
                            };
                            emit(quad, image, false, 3, &lens);
                        } else emit(quad, image, false, layer.range.blend);
                    }
                    i = layer.range.end;
                    continue;
                }
                if (i == pass.range.end) break;
                const auto& q = draws[i++];
                const bool page = (atlas >> q.slot) & 1u;
                const auto tile = (root || pass.range.blend >= 3) && !page && p == paired ? indexedPlacement(q, pane) : std::nullopt;
                const bool split = !paired && window.indexedSplit;
                if (!tile || split) emit(q, slots[q.slot].handle, page,
                    pass.range.mask && i == pass.range.end ? 5 : 0, relief && !root ? &light : nullptr);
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
            if (!root && shadow) {
                auto& blur = shadows[p];
                const auto source = bgfx::getTexture(pass.target.handle);
                const auto horizontal = sample(pass, effect, false);
                ++view;
                bind(blur.horizontal);
                emit(horizontal.quad, source, false, 3, &horizontal.params);
                const auto vertical = sample(blur.horizontal, effect, true);
                ++view;
                bind(blur.output);
                emit(vertical.quad, bgfx::getTexture(blur.horizontal.target.handle), false, 3, &vertical.params);
                auto content = surface(pass);
                content.opacity = 255;
                emit(content, source, false, 0);
                list[step].target = blur.output.target;
                list[step].clip = blur.output.clip;
            }
            ++view;
        }
    }
    record(window, *plan);
    renderer.finishFrame(indexed, written/6, used);
    return MIR_BGFX_OK;
}

} // namespace

int mir_bgfx_composed_frame(uint64_t owner, const mir_bgfx_plan* plan,
                            const mir_raster_quad* draws, size_t count, uint64_t atlas,
                            const mir_bgfx_group* groups, size_t n, int paired) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    return composed(owner, plan, draws, count, atlas, groups, n, paired, nullptr);
}

int mir_bgfx_styled_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_raster_quad* draws, size_t count, uint64_t atlas,
                          const int32_t* words, size_t size, int paired) {
    if (words && size && (words[0] == -4 || words[0] == -5)) {
        if (!plan || paired || size < 5 || (words[1] < 1 || words[1] > (words[0] == -4 ? 3 : 2))) return MIR_BGFX_INVALID;
        const size_t header = 4 + words[1];
        if (size < header || words[3] != plan->clip.width || words[4] != plan->clip.height)
            return MIR_BGFX_INVALID;
        const uint32_t argb = header >= 6 ? uint32_t(words[5]) : 0xff112233;
        if ((argb >> 24) != 255) return MIR_BGFX_INVALID;
        const uint32_t clear = (argb << 8) | 255;
        if (words[0] == -5)
            return terrainFrame(owner, plan, draws, count, atlas, words, size, header, clear);
        if (size != header) return MIR_BGFX_INVALID;
        auto view = mir::Perspective::make(plan->camera, words[3], words[4], words[2]);
        if (!view) return MIR_BGFX_INVALID;
        const size_t screenStart = header == 7 ? size_t(words[6]) : count;
        if (screenStart > count) return MIR_BGFX_INVALID;
        return quadFrame(owner, plan, draws, count, {}, false, &*view, clear, screenStart);
    }
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if ((size && !words) || size%5) return MIR_BGFX_INVALID;
    if (size > 45) return MIR_BGFX_LIMIT;
    const int32_t* effect = nullptr;
    if (size && words[size-5] < 0) {
        size -= 5;
        effect = words + size;
        if (effect[0] == -3) {
            if (size != 5 || words[3] != 0 || words[4] != 0 ||
                effect[1] < 0 || effect[1] >= 360000 || effect[2] < 0 || effect[2] > 90000 ||
                effect[3] < 0 || effect[3] > 1000 || effect[4]) return MIR_BGFX_INVALID;
        } else if (effect[0] == -2) {
            if (size != 10 || words[3] != 3 || words[8] != 4 ||
                effect[1] < 0 || effect[2] < 0 || effect[3] < 0 || effect[3] > 65535 ||
                effect[4] < 1000 || effect[4] > 16000) return MIR_BGFX_INVALID;
        } else if (effect[0] != -1 || size != 5 || effect[1] < 0 || effect[1] > 64 ||
            effect[3] < -512 || effect[3] > 512 || effect[4] < -512 || effect[4] > 512) return MIR_BGFX_INVALID;
    }
    if (size > 40) return MIR_BGFX_LIMIT;
    mir_bgfx_group groups[8]{};
    for (size_t i = 0; i < size; i += 5) {
        groups[i/5] = {uint32_t(words[i]),uint32_t(words[i+1]),uint32_t(words[i+2]),
                       uint32_t(words[i+3]),uint32_t(words[i+4])};
    }
    return composed(owner, plan, draws, count, atlas, groups, size/5, paired, effect);
}
