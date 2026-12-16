/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "bgfx_plan.hpp"
#include <mir/bgfx_shaders.hpp>
#include <bgfx/bgfx.h>
#include <cstring>

namespace mir::reference {

struct Vertex {
    float x, y, z, u, v;
    uint8_t r, g, b, a;
    float localX = 0, localY = 0, halfWidth = 0, halfHeight = 0;
    float radius = 0, scale = 0;
    float minU = 0, minV = 0, maxU = 0, maxV = 0;
};

struct Pixel { uint8_t r, g, b, a; };

inline Pixel gpuMarkerPixel(int x, int y) {
    const float dx = x + 0.5f - markerAnchorX;
    const float dy = y + 0.5f - markerAnchorY;
    // Keep a transparent gap between the pin and ring even under bilinear filtering.
    if (dy < -20) {
        const float head = dx * dx + (dy + 32) * (dy + 32);
        const bool tail = dy > -32 && std::abs(dx) * 12 <= (-20 - dy) * 7;
        const bool pin = head >= 3 * 3 && (head < 7 * 7 || tail);
        return {255, 255, 255, uint8_t(pin ? 255 : 0)};
    }
    const float radiusSquared = dx * dx + dy * dy;
    const bool ring = radiusSquared >= 14 * 14 && radiusSquared < 18 * 18;
    return {255, 0, 255, uint8_t(ring ? 255 : 0)};
}

inline bgfx::TextureHandle createTexture(Texture kind) {
    std::array<Pixel, textureEdge * textureEdge> pixels;
    const int edge = kind == Texture::White ? 1 : textureEdge;
    for (int y = 0; y < edge; ++y) {
        for (int x = 0; x < edge; ++x) {
            Pixel color{255, 255, 255, 255};
            if (kind == Texture::Grid) {
                if (x < 2 || y < 2) color = {125, 165, 190, 255};
                else if ((x < 32) == (y < 32)) color = {39, 72, 94, 255};
                else color = {29, 55, 75, 255};
            } else if (kind == Texture::Disc) {
                const int dx = 2 * x + 1 - edge, dy = 2 * y + 1 - edge;
                if (dx * dx + dy * dy > edge * edge) color.a = 0;
            } else if (kind == Texture::GpuMarker) {
                color = gpuMarkerPixel(x, y);
            }
            pixels[y * edge + x] = color;
        }
    }
    const bool marker = kind == Texture::Disc || kind == Texture::GpuMarker;
    const auto flags = marker ? BGFX_SAMPLER_U_CLAMP | BGFX_SAMPLER_V_CLAMP : BGFX_SAMPLER_POINT;
    return bgfx::createTexture2D(edge, edge, false, 1, bgfx::TextureFormat::RGBA8, flags,
                                 bgfx::copy(pixels.data(), edge * edge * sizeof(Pixel)));
}

inline bgfx::ProgramHandle createProgram(bgfx_shaders::Backend backend) {
    const auto shaders = bgfx_shaders::fixture(backend);
    if (shaders.vertex.empty() || shaders.fragment.empty()) return BGFX_INVALID_HANDLE;
    auto load = [](auto bytes) {
        return bgfx::createShader(bgfx::makeRef(bytes.data(), uint32_t(bytes.size())));
    };
    auto vertex = load(shaders.vertex);
    if (!bgfx::isValid(vertex)) return BGFX_INVALID_HANDLE;
    auto fragment = load(shaders.fragment);
    bgfx::ProgramHandle program = BGFX_INVALID_HANDLE;
    if (bgfx::isValid(fragment)) {
        program = bgfx::createProgram(vertex, fragment);
        bgfx::destroy(fragment);
    }
    bgfx::destroy(vertex);
    return program;
}

struct Resources {
    bgfx::VertexLayout layout;
    bgfx::ProgramHandle program = BGFX_INVALID_HANDLE;
    bgfx::UniformHandle sampler = BGFX_INVALID_HANDLE;
    std::array<bgfx::TextureHandle, 4> textures{{
        BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE
    }};

    bool initialize(bgfx_shaders::Backend backend) {
        layout.begin()
            .add(bgfx::Attrib::Position, 3, bgfx::AttribType::Float)
            .add(bgfx::Attrib::TexCoord0, 2, bgfx::AttribType::Float)
            .add(bgfx::Attrib::Color0, 4, bgfx::AttribType::Uint8, true)
            .add(bgfx::Attrib::TexCoord1, 4, bgfx::AttribType::Float)
            .add(bgfx::Attrib::TexCoord2, 2, bgfx::AttribType::Float)
            .add(bgfx::Attrib::TexCoord3, 4, bgfx::AttribType::Float)
            .end();
        if (layout.getStride() != sizeof(Vertex)) return false;
        program = createProgram(backend);
        if (!bgfx::isValid(program)) return false;
        sampler = bgfx::createUniform("s_tex", bgfx::UniformType::Sampler);
        if (!bgfx::isValid(sampler)) return false;
        for (auto kind : {Texture::Grid, Texture::White, Texture::Disc, Texture::GpuMarker}) {
            auto& handle = textures[size_t(kind)];
            handle = createTexture(kind);
            if (!bgfx::isValid(handle)) return false;
        }
        return true;
    }

    void release() {
        for (auto texture : textures) if (bgfx::isValid(texture)) bgfx::destroy(texture);
        if (bgfx::isValid(sampler)) bgfx::destroy(sampler);
        if (bgfx::isValid(program)) bgfx::destroy(program);
        *this = {};
    }

    void submit(bgfx::ViewId view, const Draw& draw, const bgfx::TransientVertexBuffer& buffer,
                uint32_t first, float width, float height) const {
        auto vertex = [&](float x, float y, UV uv) {
            return Vertex{x * 2 / width - 1, 1 - y * 2 / height, 0, uv.u, uv.v,
                          draw.r, draw.g, draw.b, draw.a};
        };
        const auto tl = vertex(draw.left, draw.top, draw.uv[0]);
        const auto tr = vertex(draw.right, draw.top, draw.uv[1]);
        const auto br = vertex(draw.right, draw.bottom, draw.uv[2]);
        const auto bl = vertex(draw.left, draw.bottom, draw.uv[3]);
        const Vertex quad[]{tl, tr, br, tl, br, bl};
        std::memcpy(buffer.data + first * sizeof(Vertex), quad, sizeof(quad));
        bgfx::setVertexBuffer(0, &buffer, first, 6);
        bgfx::setTexture(0, sampler, textures[size_t(draw.texture)]);
        bgfx::setState(BGFX_STATE_WRITE_RGB | (draw.blend ? BGFX_STATE_BLEND_ALPHA : 0));
        bgfx::submit(view, program);
    }
};

} // namespace mir::reference
