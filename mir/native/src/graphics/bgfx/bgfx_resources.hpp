/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "../reference_pixels.hpp"
#include <mir/bgfx_shaders.hpp>
#include <bgfx/bgfx.h>
#include <cstring>

namespace mir::reference {

inline bgfx::TextureHandle createTexture(Texture kind) {
    std::array<Pixel, textureEdge * textureEdge> pixels;
    const int edge = kind == Texture::White ? 1 : textureEdge;
    fillTexture(kind, pixels.data(), edge);
    const bool marker = kind == Texture::Disc || kind == Texture::GpuMarker;
    const auto flags = marker ? BGFX_SAMPLER_U_CLAMP | BGFX_SAMPLER_V_CLAMP : BGFX_SAMPLER_POINT;
    return bgfx::createTexture2D(edge, edge, false, 1, bgfx::TextureFormat::RGBA8, flags,
                                 bgfx::copy(pixels.data(), edge * edge * sizeof(Pixel)));
}

inline bgfx::ProgramHandle createProgram(bgfx_shaders::Backend backend, bool effect = false) {
    const auto shaders = effect ? bgfx_shaders::effect(backend) : bgfx_shaders::fixture(backend);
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
    bgfx::ProgramHandle effect = BGFX_INVALID_HANDLE;
    bgfx::UniformHandle parameters = BGFX_INVALID_HANDLE;
    bgfx_shaders::Backend backend{};

    bool prepareEffect() {
        if (!bgfx::isValid(effect)) effect = createProgram(backend, true);
        if (!bgfx::isValid(parameters))
            parameters = bgfx::createUniform("u_mirEffect", bgfx::UniformType::Vec4, 3);
        return bgfx::isValid(effect) && bgfx::isValid(parameters);
    }

    bgfx::UniformHandle sampler = BGFX_INVALID_HANDLE;
    std::array<bgfx::TextureHandle, 4> textures{{
        BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE, BGFX_INVALID_HANDLE
    }};

    bool initialize(bgfx_shaders::Backend backend) {
        this->backend = backend;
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
        if (bgfx::isValid(effect)) bgfx::destroy(effect);
        if (bgfx::isValid(parameters)) bgfx::destroy(parameters);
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
