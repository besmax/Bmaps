/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "bgfx_resources.hpp"
#include <mir/graphics/bgfx/bgfx_raster.h>
#include "../../vector/geometry_cache.hpp"
#include "../../vector/indexed_geometry.hpp"

namespace mir::mvt {

struct TilePlacement {
    float x, y, ux, uy, vx, vy;
};

class IndexedBuffer {
public:
    IndexedBuffer(const IndexedBuffer&) = delete;
    IndexedBuffer& operator=(const IndexedBuffer&) = delete;
    ~IndexedBuffer() {
        if (bgfx::isValid(index_)) bgfx::destroy(index_);
        if (bgfx::isValid(vertex_)) bgfx::destroy(vertex_);
    }

    static std::unique_ptr<IndexedBuffer> create(const IndexedBatch& batch, const bgfx::VertexLayout& layout) {
        if (batch.vertices.empty() || batch.vertices.size() > 65535 || batch.indices.empty() ||
            batch.indices.size() > 3 * 65535 || batch.indices.size() % 3 ||
            layout.getStride() != sizeof(reference::Vertex) ||
            *std::max_element(batch.indices.begin(), batch.indices.end()) >= batch.vertices.size()) return {};
        std::unique_ptr<IndexedBuffer> result(new IndexedBuffer);
        result->vertex_ = bgfx::createVertexBuffer(bgfx::copy(batch.vertices.data(),
            uint32_t(batch.vertices.size() * sizeof(reference::Vertex))), layout);
        if (!bgfx::isValid(result->vertex_)) return {};
        result->index_ = bgfx::createIndexBuffer(bgfx::copy(batch.indices.data(),
            uint32_t(batch.indices.size() * sizeof(std::uint16_t))));
        if (!bgfx::isValid(result->index_)) return {};
        return result;
    }

    static bool transform(TilePlacement p, float width, float height, std::array<float,16>& matrix) {
        const auto determinant = p.ux*p.vy - p.uy*p.vx;
        if (!std::isfinite(determinant) || determinant == 0 || !(width > 0) || !(height > 0) ||
            !std::isfinite(width) || !std::isfinite(height)) return false;
        matrix = {
            2*p.ux/width, -2*p.uy/height, 0, 0,
            2*p.vx/width, -2*p.vy/height, 0, 0,
            0, 0, 1, 0,
            2*p.x/width-1, 1-2*p.y/height, 0, 1
        };
        for (float value : matrix) if (!std::isfinite(value)) return false;
        return true;
    }

    bool submit(bgfx::ViewId view, const reference::Resources& resources,
                TilePlacement p, float width, float height) const {
        std::array<float,16> matrix;
        if (!transform(p, width, height, matrix)) return false;
        bgfx::setTransform(matrix.data());
        bgfx::setVertexBuffer(0, vertex_);
        bgfx::setIndexBuffer(index_);
        bgfx::setTexture(0, resources.sampler, resources.textures[size_t(reference::Texture::White)]);
        bgfx::setState(BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A | BGFX_STATE_MSAA |
                       BGFX_STATE_BLEND_FUNC(BGFX_STATE_BLEND_ONE, BGFX_STATE_BLEND_INV_SRC_ALPHA));
        bgfx::submit(view, resources.program);
        return true;
    }

private:
    IndexedBuffer() = default;
    bgfx::VertexBufferHandle vertex_ = BGFX_INVALID_HANDLE;
    bgfx::IndexBufferHandle index_ = BGFX_INVALID_HANDLE;
};


/// Supply tile ownership and prepared buffers on misses. The variant includes ordered paints.
struct GeometrySubmission {
    GeometryKey key;
    TilePlacement placement;
    std::unique_ptr<const GeometryTile> tile;
    const IndexedBatch* batch;
};

int geometryFrame(uint64_t owner, const mir_bgfx_plan& plan, std::span<GeometrySubmission> tiles);
}
