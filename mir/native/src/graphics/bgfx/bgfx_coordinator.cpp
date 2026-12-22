/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "bgfx_revision_patch.hpp"
#include "bgfx_raster.hpp"
#include "bgfx_plane.hpp"
#include "bgfx_geometry.hpp"
#include "bgfx_fatal.hpp"
#include "bgfx_owner.hpp"

#include "bgfx_targets.hpp"
#include <bit>
#include <cstring>
#include <mutex>
#include <thread>
#include <type_traits>

namespace {

using mir::bgfx_shaders::Backend;
using mir::reference::Frame;
constexpr auto resetFlags = BGFX_RESET_FLIP_AFTER_RENDER;

struct Window {
    uint64_t generation = 0;
    void* handle = nullptr;
    uint16_t width = 0, height = 0;
    bgfx::FrameBufferHandle target = BGFX_INVALID_HANDLE;
    uint64_t scene = 0;
    int64_t revision = 0, timestamp = 0;
    bool indexedSplit = false;
};

struct RasterTexture {
    bgfx::TextureHandle handle = BGFX_INVALID_HANDLE;
    uint16_t width = 0, height = 0;

    size_t bytes() const { return size_t(width) * height * 4; }
};

uint32_t readWord(const uint8_t* p) {
    return p[0] | p[1] << 8 | p[2] << 16 | uint32_t(p[3]) << 24;
}

bool opaqueBackground(const mir::mvt::IndexedBatch& batch) {
    // Both triangles must span the same diagonal, in either winding.
    unsigned corners[2]{};
    for (size_t i = 0; i < 6; ++i) {
        const auto& v = batch.vertices[batch.indices[i]];
        if (v.a != 255 || (v.x != 0 && v.x != 1) || (v.y != 0 && v.y != 1)) return false;
        corners[i / 3] |= 1u << (unsigned(v.x) + 2 * unsigned(v.y));
    }
    const auto shared = corners[0] & corners[1];
    return (corners[0] | corners[1]) == 0b1111 && (shared == 0b1001 || shared == 0b0110);
}

bool decodeBatch(mir::mvt::IndexedBatch& batch, const uint8_t* p, uint32_t vertices, uint32_t indices) {
    batch.vertices.reserve(vertices);
    for (uint32_t i = 0; i < vertices; ++i, p += 12) {
        const auto x = std::bit_cast<float>(readWord(p));
        const auto y = std::bit_cast<float>(readWord(p + 4));
        if (!(x >= 0 && x <= 1 && y >= 0 && y <= 1) ||
            p[8] > p[11] || p[9] > p[11] || p[10] > p[11]) return false;
        batch.vertices.push_back({x, y, 0, 0, 0, p[8], p[9], p[10], p[11]});
    }
    batch.indices.reserve(indices);
    for (uint32_t i = 0; i < indices; ++i, p += 2) {
        const uint16_t index = p[0] | p[1] << 8;
        if (index >= vertices) return false;
        batch.indices.push_back(index);
    }
    return opaqueBackground(batch);
}

struct IndexedTiles {
    static constexpr size_t uploadLimit = 8 * 1024 * 1024;
    static constexpr size_t bufferLimit = 32 * 1024 * 1024;
    struct Tile {
        std::unique_ptr<mir::mvt::IndexedBuffer> buffer;
        size_t bytes = 0;
    };
    std::array<Tile, 64> slots{};
    size_t resident = 0, retired = 0, uploaded = 0, reserved = 0;
    unsigned attempts = 0;
    uint64_t indexedDraws = 0, rasterDraws = 0, lastUploaded = 0;

    void retire(uint32_t slot) {
        auto& tile = slots[slot];
        resident -= tile.bytes;
        retired += tile.bytes;
        tile = {};
    }

    void frameComplete(uint32_t indexed, uint32_t raster) {
        indexedDraws = indexed;
        rasterDraws = raster;
        lastUploaded = uploaded;
        retired = uploaded = reserved = attempts = 0;
    }

    int upload(uint32_t slot, const uint8_t* data, size_t bytes, const bgfx::VertexLayout& layout) {
        if (!data || bytes < 8) return MIR_BGFX_INVALID;
        const auto vertices = readWord(data), indices = readWord(data + 4);
        if (vertices > 65535 || indices > 3 * 65535) return MIR_BGFX_LIMIT;
        if (vertices < 4 || indices < 6 || indices % 3 || bytes != 8 + 12 * vertices + 2 * indices)
            return MIR_BGFX_INVALID;
        const size_t size = vertices * sizeof(mir::reference::Vertex) + indices * sizeof(uint16_t);
        if (attempts >= 256 || size > uploadLimit - reserved || resident + retired + size > bufferLimit)
            return MIR_BGFX_LIMIT;
        ++attempts;
        mir::mvt::IndexedBatch batch;
        if (!decodeBatch(batch, data + 8, vertices, indices)) return MIR_BGFX_INVALID;

        // Even a failed index allocation can leave a vertex buffer queued for destruction.
        retired += size;
        reserved += size;
        auto buffer = mir::mvt::IndexedBuffer::create(batch, layout);
        if (!buffer) return MIR_BGFX_RESOURCES;
        retire(slot);
        retired -= size;
        uploaded += size;
        resident += size;
        slots[slot] = {std::move(buffer), size};
        return MIR_BGFX_OK;
    }
};

struct RasterTextures {
    static constexpr size_t uploadLimit = 8 * 1024 * 1024;
    static constexpr size_t textureLimit = 128 * 1024 * 1024;
    // Tiny uploads can exhaust the command queue long before the byte limit.
    static constexpr unsigned maxUploads = 256;

    std::array<RasterTexture, 64> slots{};
    size_t resident = 0, retired = 0, uploaded = 0;
    unsigned uploads = 0;

    void retire(RasterTexture& texture) {
        if (!bgfx::isValid(texture.handle)) return;
        bgfx::destroy(texture.handle);
        // Destruction is queued after draws. Charge both allocations until frame().
        resident -= texture.bytes();
        retired += texture.bytes();
        texture = {};
    }

    void clear() {
        for (auto& texture : slots) retire(texture);
    }

    void frameComplete() {
        retired = uploaded = uploads = 0;
    }

    int validateQuad(const mir_raster_quad& quad) const {
        if (quad.slot >= slots.size()) return MIR_BGFX_LIMIT;
        if (!bgfx::isValid(slots[quad.slot].handle)) return MIR_BGFX_RESOURCES;
        for (float value : quad.xy) if (!std::isfinite(value * 2)) return MIR_BGFX_INVALID;
        for (float value : quad.uv) if (!std::isfinite(value)) return MIR_BGFX_INVALID;
        return MIR_BGFX_OK;
    }

    int upload(uint32_t slot, uint32_t width, uint32_t height, const uint8_t* pixels, size_t bytes) {
        if (!pixels || !width || !height) return MIR_BGFX_INVALID;
        const auto limit = bgfx::getCaps()->limits.maxTextureSize;
        if (slot >= slots.size() || width > limit || height > limit ||
            width > UINT16_MAX || height > UINT16_MAX) return MIR_BGFX_LIMIT;
        if (uint64_t(width) * height * 4 != bytes) return MIR_BGFX_INVALID;
        if (bytes > uploadLimit - uploaded || uploads >= maxUploads) return MIR_BGFX_LIMIT;

        auto& texture = slots[slot];
        if (texture.width != width || texture.height != height) {
            if (resident + retired + bytes > textureLimit) return MIR_BGFX_LIMIT;
            const auto handle = bgfx::createTexture2D(uint16_t(width), uint16_t(height), false, 1,
                                                       bgfx::TextureFormat::RGBA8, mir::raster::samplerFlags);
            if (!bgfx::isValid(handle)) return MIR_BGFX_RESOURCES;
            retire(texture);
            texture = {handle, uint16_t(width), uint16_t(height)};
            resident += bytes;
        }
        bgfx::updateTexture2D(texture.handle, 0, 0, 0, 0, texture.width, texture.height,
                              bgfx::copy(pixels, uint32_t(bytes)));
        uploaded += bytes;
        ++uploads;
        return MIR_BGFX_OK;
    }
};

struct Coordinator {
    std::mutex mutex;
    mir::BgfxLease lease;
    mir::BgfxFatal callbacks;
    std::thread::id thread;
    uint64_t serial = 0;
    uint64_t owner = 0;
    std::array<Window, MIR_BGFX_MAX_WINDOWS> windows{};
    mir::reference::Resources resources;
    RasterTextures raster;
    mir::raster::Targets targets;
    IndexedTiles indexed;
    std::optional<mir::mvt::GeometryCache<mir::mvt::IndexedBuffer>> geometry;
    uint64_t geometryFence{};

    int checkPrimary(uint64_t generation) const {
        if (windows.front().generation != generation) return MIR_BGFX_STALE;
        for (size_t i = 1; i < windows.size(); ++i) {
            if (windows[i].generation) return MIR_BGFX_UNSUPPORTED;
        }
        return MIR_BGFX_OK;
    }

    void finishFrame(uint32_t indexedDraws = 0, uint32_t rasterDraws = 0, uint32_t used = 0) {
        targets.trim(used);
        bgfx::frame();
        targets.frameComplete();
        raster.frameComplete();
        indexed.frameComplete(indexedDraws, rasterDraws);
    }

    int check(uint64_t token) const {
        if (!owner || owner != token) return MIR_BGFX_STALE;
        if (thread != std::this_thread::get_id()) return MIR_BGFX_THREAD;
        return MIR_BGFX_OK;
    }

    Window* find(uint64_t generation) {
        for (auto& window : windows) if (window.generation == generation) return &window;
        return nullptr;
    }

    bgfx::ViewId view(const Window& window) const {
        return static_cast<bgfx::ViewId>(&window - windows.data());
    }

    void release() {
        for (auto& window : windows) {
            if (bgfx::isValid(window.target)) bgfx::destroy(window.target);
            window = {};
        }
        geometry.reset();
        indexed = {};
        targets.clear();
        raster.clear();
        resources.release();
        bgfx::shutdown();
        raster.frameComplete();
        owner = 0;
    }

    void disarm() {
        callbacks.disarm();
        thread = {};
        lease.release();
    }
};

Coordinator renderer;

int dimensions(int width, int height, uint32_t limit) {
    if (width <= 0 || height <= 0) return MIR_BGFX_INVALID;
    if (width > UINT16_MAX || height > UINT16_MAX ||
        uint32_t(width) > limit || uint32_t(height) > limit) return MIR_BGFX_LIMIT;
    return MIR_BGFX_OK;
}

bgfx::SwapChain swapChain(void* window, int width, int height) {
    // A bare SwapChain leaves the color format unspecified on Metal.
    auto desc = bgfx::Init{}.swapChain;
    desc.nwh = window;
    desc.width = width;
    desc.height = height;
    return desc;
}

int initialize(int backend, const bgfx::SwapChain& desc) {
    bgfx::Init init;
    Backend shaders = Backend::Vulkan;
    switch (backend) {
        case MIR_BGFX_NOOP: init.type = bgfx::RendererType::Noop; break;
        case MIR_BGFX_VULKAN: init.type = bgfx::RendererType::Vulkan; break;
        case MIR_BGFX_GLES:
            init.type = bgfx::RendererType::OpenGLES;
            shaders = Backend::Gles;
            break;
        case MIR_BGFX_METAL:
            init.type = bgfx::RendererType::Metal;
            shaders = Backend::Metal;
            break;
        default: return MIR_BGFX_INVALID;
    }
    init.fallback = false;
    init.callback = &renderer.callbacks;
    // Noop advertises every feature. bgfx adds the actual threading mode after this mask.
    init.capabilities &= ~BGFX_CAPS_RENDERER_MULTITHREADED;
    init.reset = resetFlags;
    init.swapChain = desc;
    if (backend == MIR_BGFX_VULKAN) init.swapChain.maxFrameLatency = 1;
    if (!bgfx::init(init)) return MIR_BGFX_INIT;
    const auto& caps = *bgfx::getCaps();
    if (bgfx::getRendererType() != init.type || (caps.supported & BGFX_CAPS_RENDERER_MULTITHREADED)) {
        renderer.release();
        return MIR_BGFX_INIT;
    }
    if (dimensions(desc.width, desc.height, caps.limits.maxTextureSize) || !caps.limits.maxViews) {
        renderer.release();
        return MIR_BGFX_LIMIT;
    }
    if (!renderer.resources.initialize(shaders)) {
        renderer.release();
        return MIR_BGFX_RESOURCES;
    }
    return MIR_BGFX_OK;
}

// Pinned Noop reports no back-buffer formats, so its primary cannot use reset().
int resizeNoop(const bgfx::SwapChain& desc) {
    auto saved = renderer.windows;
    const auto owner = renderer.owner;
    renderer.release();
    if (int status = initialize(MIR_BGFX_NOOP, desc)) return status;
    for (auto& window : saved) {
        if (!bgfx::isValid(window.target)) continue;
        window.target = bgfx::createFrameBuffer(swapChain(window.handle, window.width, window.height));
        if (!bgfx::isValid(window.target)) {
            renderer.release();
            return MIR_BGFX_RESOURCES;
        }
        renderer.windows[&window - saved.data()] = window;
    }
    renderer.windows[0] = saved[0];
    renderer.owner = owner;
    return MIR_BGFX_OK;
}

int startArmed(int backend, void* window, int width, int height, uint64_t* owner) {
    if (!owner || (!window && backend != MIR_BGFX_NOOP)) return MIR_BGFX_INVALID;
    if (int status = dimensions(width, height, UINT16_MAX)) return status;
    if (renderer.serial == UINT64_MAX) return MIR_BGFX_LIMIT;

    if (int status = initialize(backend, swapChain(window, width, height))) return status;
    renderer.owner = ++renderer.serial;
    renderer.windows[0] = {renderer.owner, window, uint16_t(width), uint16_t(height)};
    *owner = renderer.owner;
    return MIR_BGFX_OK;
}

} // namespace

int mir_bgfx_arm(const char* absolute_path, const char* token) {
    std::lock_guard lock(renderer.mutex);
    if (!renderer.lease.acquire()) return MIR_BGFX_BUSY;
    if (int status = renderer.callbacks.arm(absolute_path, token)) {
        renderer.lease.release();
        return status;
    }
    renderer.thread = std::this_thread::get_id();
    return MIR_BGFX_OK;
}

int mir_bgfx_start(int backend, void* window, int width, int height, uint64_t* owner) {
    std::lock_guard lock(renderer.mutex);
    if (renderer.owner) return MIR_BGFX_BUSY;
    if (renderer.thread == std::thread::id{})
        return mir::BgfxLease::busy() ? MIR_BGFX_BUSY : MIR_BGFX_INVALID;
    if (renderer.thread != std::this_thread::get_id()) return MIR_BGFX_THREAD;
    int status = startArmed(backend, window, width, height, owner);
    if (status != MIR_BGFX_OK) renderer.disarm();
    return status;
}

int mir_bgfx_add(uint64_t owner, void* window, int width, int height, uint64_t* generation) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!window || !generation) return MIR_BGFX_INVALID;
    for (const auto& current : renderer.windows) {
        if (current.handle == window) return MIR_BGFX_INVALID;
    }
    const auto& caps = *bgfx::getCaps();
    if (!(caps.supported & BGFX_CAPS_SWAP_CHAIN)) return MIR_BGFX_UNSUPPORTED;
    if (int status = dimensions(width, height, caps.limits.maxTextureSize)) return status;
    auto* slot = renderer.find(0);
    if (!slot || renderer.serial == UINT64_MAX || renderer.view(*slot) >= caps.limits.maxViews ||
        renderer.view(*slot) > caps.limits.maxFrameBuffers) return MIR_BGFX_LIMIT;
    const auto target = bgfx::createFrameBuffer(swapChain(window, width, height));
    if (!bgfx::isValid(target)) return MIR_BGFX_RESOURCES;
    *slot = {++renderer.serial, window, uint16_t(width), uint16_t(height), target};
    *generation = slot->generation;
    return MIR_BGFX_OK;
}

int mir_bgfx_resize(uint64_t owner, uint64_t generation, int width, int height, uint64_t* next) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    auto* slot = renderer.find(generation);
    if (!generation || !slot) return MIR_BGFX_STALE;
    if (!next) return MIR_BGFX_INVALID;
    if (renderer.serial == UINT64_MAX) return MIR_BGFX_LIMIT;
    if (int status = dimensions(width, height, bgfx::getCaps()->limits.maxTextureSize)) return status;
    const auto desc = swapChain(slot->handle, width, height);
    if (bgfx::isValid(slot->target)) bgfx::updateSwapChain(slot->target, desc);
    else if (bgfx::getRendererType() == bgfx::RendererType::Noop) {
        if (int status = resizeNoop(desc)) {
            renderer.disarm();
            return status;
        }
    } else {
        // A primary swap-chain reset preserves ordinary sampled textures.
        // reset resolves Count to the active format, which can differ from the requested BGRA8.
        auto resize = desc;
        resize.formatColor = bgfx::TextureFormat::Count;
        resize.formatDepthStencil = bgfx::TextureFormat::Count;
        bgfx::reset(resetFlags, &resize);
    }
    const bool split = slot->indexedSplit;
    *slot = {++renderer.serial, slot->handle, uint16_t(width), uint16_t(height), slot->target};
    slot->indexedSplit = split;
    *next = slot->generation;
    return MIR_BGFX_OK;
}

int mir_bgfx_remove(uint64_t owner, uint64_t generation) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    auto* slot = renderer.find(generation);
    if (!generation || !slot) return MIR_BGFX_STALE;
    if (!bgfx::isValid(slot->target)) return MIR_BGFX_INVALID;
    bgfx::resetView(renderer.view(*slot));
    bgfx::destroy(slot->target);
    // Drain the destruction command before returning the native window to its owner.
    renderer.finishFrame();
    *slot = {};
    return MIR_BGFX_OK;
}

int mir_bgfx_stop(uint64_t owner) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    renderer.release();
    renderer.disarm();
    return MIR_BGFX_OK;
}

namespace {

int validate(const Window& window, const mir_bgfx_plan& p) {
    const auto& clip = p.clip;
    if (p.gpu_marker > 1 || p.revision_patch > 1 || p.base_marker > 1 ||
        (p.gpu_marker && p.base_marker)) return MIR_BGFX_INVALID;
    if (clip.x < 0 || clip.y < 0 || clip.width <= 0 || clip.height <= 0 ||
        clip.x > window.width - clip.width || clip.y > window.height - clip.height)
        return MIR_BGFX_INVALID;
    const auto& camera = p.camera;
    mir_screen_point center;
    if (mir_camera_project(&camera, camera.center, &center) != MIR_OK ||
        p.grid_rgb > 0xffffff || !std::isfinite(p.marker_x) || !std::isfinite(p.marker_y) ||
        !std::isfinite(p.marker_radius) || p.marker_radius < 0) return MIR_BGFX_INVALID;
    if (p.scene_revision < window.scene || camera.revision < window.revision ||
        camera.timestamp_nanos < window.timestamp) return MIR_BGFX_STALE;
    return MIR_BGFX_OK;
}

void record(Window& window, const mir_bgfx_plan& p) {
    window.scene = p.scene_revision;
    window.revision = p.camera.revision;
    window.timestamp = p.camera.timestamp_nanos;
}

int prepare(const Window& window, const mir_bgfx_plan& p, Frame& frame) {
    if (int status = validate(window, p)) return status;
    frame = mir::reference::plan(p, window.width, window.height);
    for (const auto& uv : frame.draws[0].uv) {
        if (!std::isfinite(uv.u) || !std::isfinite(uv.v)) return MIR_BGFX_LIMIT;
    }
    const auto& marker = frame.draws[2];
    if (!std::isfinite(marker.left * 2) || !std::isfinite(marker.right * 2) ||
        !std::isfinite(marker.top * 2) || !std::isfinite(marker.bottom * 2)) return MIR_BGFX_LIMIT;
    return MIR_BGFX_OK;
}

void configureView(bgfx::ViewId view, const Window& window, mir_bgfx_clip clip) {
    bgfx::setViewFrameBuffer(view, window.target);
    bgfx::setViewRect(view, 0, 0, window.width, window.height);
    bgfx::setViewClear(view, BGFX_CLEAR_COLOR, 0x112233ff);
    bgfx::setViewScissor(view, uint16_t(clip.x), uint16_t(clip.y), uint16_t(clip.width), uint16_t(clip.height));
    bgfx::setViewMode(view, bgfx::ViewMode::Sequential);
    bgfx::setViewTransform(view, nullptr, nullptr);
}

} // namespace

int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan* plans, size_t count) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!plans || !count || count > renderer.windows.size()) return MIR_BGFX_INVALID;

    std::array<Frame, MIR_BGFX_MAX_WINDOWS> frames;
    std::array<const mir_bgfx_plan*, MIR_BGFX_MAX_WINDOWS> byView{};
    uint32_t draws = 0;
    uint32_t vertices = 0;
    for (size_t i = 0; i < count; ++i) {
        const auto& p = plans[i];
        const auto* slot = renderer.find(p.generation);
        if (!p.generation || !slot) return MIR_BGFX_STALE;
        const auto view = renderer.view(*slot);
        if (byView[view]) return MIR_BGFX_INVALID;
        if (int status = prepare(*slot, p, frames[view])) return status;
        byView[view] = &p;
        const uint32_t sceneDraws = (p.marker_radius > 0 ? 3 : 2) + frames[view].gpuMarker.has_value();
        draws += sceneDraws;
        vertices += sceneDraws * 6;
        if (mir::reference::showRevisionPatch(p, slot->width, slot->height)) {
            ++draws;
            vertices += mir::reference::revisionPatchVertices;
        }
    }
    for (const auto& slot : renderer.windows) {
        if (slot.generation && !byView[renderer.view(slot)]) return MIR_BGFX_INVALID;
    }

    // Reserve the entire batch before recording any view or advancing any revision.
    const auto& resources = renderer.resources;
    if (draws > bgfx::getCaps()->limits.maxDrawCalls ||
        bgfx::getAvailTransientVertexBuffer(vertices, resources.layout) < vertices)
        return MIR_BGFX_LIMIT;
    bgfx::TransientVertexBuffer buffer;
    bgfx::allocTransientVertexBuffer(&buffer, vertices, resources.layout);
    uint32_t first = 0;
    for (auto& slot : renderer.windows) {
        if (!slot.generation) continue;
        const auto view = renderer.view(slot);
        const auto& frame = frames[view];
        const auto& p = *byView[view];
        configureView(view, slot, frame.clip);
        for (const auto& draw : frame.draws) {
            if (draw.texture == mir::reference::Texture::Disc && !p.marker_radius) continue;
            resources.submit(view, draw, buffer, first, slot.width, slot.height);
            first += 6;
        }
        if (frame.gpuMarker) {
            resources.submit(view, *frame.gpuMarker, buffer, first, slot.width, slot.height);
            first += 6;
        }
        if (mir::reference::showRevisionPatch(p, slot.width, slot.height)) {
            mir::reference::writeRevisionPatch(buffer.data + first * sizeof(mir::reference::Vertex),
                                               slot.width, slot.height, p.camera.revision);
            bgfx::setVertexBuffer(0, &buffer, first, mir::reference::revisionPatchVertices);
            bgfx::setTexture(0, resources.sampler, resources.textures[size_t(mir::reference::Texture::White)]);
            bgfx::setState(BGFX_STATE_WRITE_RGB | BGFX_STATE_WRITE_A);
            bgfx::submit(view, resources.program);
            first += mir::reference::revisionPatchVertices;
        }
        record(slot, p);
    }
    renderer.finishFrame();
    return MIR_BGFX_OK;
}

int mir_bgfx_raster_upload(uint64_t owner, uint64_t generation, uint32_t slot,
                           uint32_t width, uint32_t height, const uint8_t* pixels, size_t bytes) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(generation)) return status;
    if (int status = renderer.raster.upload(slot, width, height, pixels, bytes)) return status;
    renderer.indexed.retire(slot);
    return MIR_BGFX_OK;
}

int mir_bgfx_indexed_upload(uint64_t owner, uint64_t generation, uint32_t slot,
                            const uint8_t* data, size_t bytes) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(generation)) return status;
    if (slot >= renderer.raster.slots.size()) return MIR_BGFX_LIMIT;
    if (!bgfx::isValid(renderer.raster.slots[slot].handle)) return MIR_BGFX_RESOURCES;
    try {
        return renderer.indexed.upload(slot, data, bytes, renderer.resources.layout);
    } catch (const std::bad_alloc&) {
        return MIR_BGFX_RESOURCES;
    }
}

int mir_bgfx_indexed_stats(uint64_t owner, uint64_t generation, uint64_t* values, size_t count) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(generation)) return status;
    if (!values || count < 4) return MIR_BGFX_INVALID;
    const auto& indexed = renderer.indexed;
    values[0] = indexed.indexedDraws;
    values[1] = indexed.rasterDraws;
    values[2] = indexed.resident;
    values[3] = indexed.lastUploaded;
    return MIR_BGFX_OK;
}

int mir_bgfx_indexed_split(uint64_t owner, uint64_t generation, int enabled) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(generation)) return status;
    if (enabled != 0 && enabled != 1) return MIR_BGFX_INVALID;
    renderer.windows.front().indexedSplit = enabled != 0;
    return MIR_BGFX_OK;
}

int mir_bgfx_raster_release(uint64_t owner, uint64_t generation, uint32_t slot) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(generation)) return status;
    auto& raster = renderer.raster;
    if (slot >= raster.slots.size()) return MIR_BGFX_LIMIT;
    renderer.indexed.retire(slot);
    raster.retire(raster.slots[slot]);
    return MIR_BGFX_OK;
}

namespace {

bool overlaps(const mir_raster_quad& quad, mir_bgfx_clip clip) {
    if (clip.width <= 0) return false;
    const auto& xy = quad.xy;
    return std::max({xy[0], xy[2], xy[4], xy[6]}) > clip.x &&
           std::min({xy[0], xy[2], xy[4], xy[6]}) < clip.x + clip.width &&
           std::max({xy[1], xy[3], xy[5], xy[7]}) > clip.y &&
           std::min({xy[1], xy[3], xy[5], xy[7]}) < clip.y + clip.height;
}

std::optional<mir::mvt::TilePlacement> indexedPlacement(const mir_raster_quad& quad, const Window& window) {
    constexpr float full[]{0, 0, 1, 0, 1, 1, 0, 1};
    if (!renderer.indexed.slots[quad.slot].buffer || quad.opacity != 255 ||
        !std::equal(std::begin(full), std::end(full), quad.uv)) return {};
    const auto& xy = quad.xy;
    const mir::mvt::TilePlacement p{xy[0], xy[1], xy[2]-xy[0], xy[3]-xy[1], xy[6]-xy[0], xy[7]-xy[1]};
    // The four projected corners round independently. Reject warps beyond a subpixel.
    constexpr double tolerance = 1.0 / 256;
    if (std::abs(double(p.x) + p.ux + p.vx - xy[4]) > tolerance ||
        std::abs(double(p.y) + p.uy + p.vy - xy[5]) > tolerance) return {};
    std::array<float, 16> matrix;
    if (!mir::mvt::IndexedBuffer::transform(p, window.width, window.height, matrix)) return {};
    return p;
}

} // namespace


namespace {

template<class Quad>
int quadFrame(uint64_t owner, const mir_bgfx_plan* plan, const Quad* quads, size_t count,
              std::optional<uint64_t> atlas = {}, bool pair = false, const mir::Perspective* plane = nullptr,
              uint32_t clear = 0x112233ff, size_t screenStart = SIZE_MAX) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (!plan || (count && !quads)) return MIR_BGFX_INVALID;
    if (int status = renderer.checkPrimary(plan->generation)) return status;
    auto& window = renderer.windows.front();
    if (int status = validate(window, *plan)) return status;

    if (screenStart < count && bgfx::getCaps()->limits.maxViews < 2) return MIR_BGFX_LIMIT;
    if (plane && (window.width != plane->width() || window.height != plane->height())) return MIR_BGFX_INVALID;
    const auto& resources = renderer.resources;
    const auto& slots = renderer.raster.slots;
    if constexpr (std::is_same_v<Quad, mir_marker_quad>) {
        constexpr size_t budget = 4 * 1024 * 1024;
        if (count > budget / (6 * sizeof(mir::reference::Vertex))) return MIR_BGFX_LIMIT;
    } else if (count > bgfx::getCaps()->limits.maxDrawCalls) {
        return MIR_BGFX_LIMIT;
    }
    if (count > UINT32_MAX / 6) return MIR_BGFX_LIMIT;
    const auto atlasSlots = atlas.value_or(0);
    const bool split = !pair && atlas && window.indexedSplit;
    auto pane = window;
    if (pair) {
        if (plan->clip.width != window.width || plan->clip.height != window.height) return MIR_BGFX_INVALID;
        if (window.width > window.height) pane.width /= 2;
        else pane.height /= 2;
        if (!pane.width || !pane.height) return MIR_BGFX_INVALID;
    }
    auto overlay = plan->clip;
    const auto left = std::max(overlay.x, window.width / 2);
    overlay.width -= left - overlay.x;
    overlay.x = left;
    auto placement = [&](const mir_raster_quad& quad) -> std::optional<mir::mvt::TilePlacement> {
        if (!atlas || ((atlasSlots >> quad.slot) & 1u) || (split && !overlaps(quad, overlay))) return {};
        return indexedPlacement(quad, pane);
    };
    uint32_t indexedDraws = 0, rasterDraws = 0, vertices = 0, previousSlot = UINT32_MAX;
    for (size_t i = 0; i < count; ++i) {
        const auto& quad = mir::raster::rasterQuad(quads[i]);
        if (int status = renderer.raster.validateQuad(quad)) return status;
        if constexpr (std::is_same_v<Quad, mir_marker_quad>) {
            if (!mir::raster::validMask(quads[i])) return MIR_BGFX_INVALID;
            if (!mir::raster::visible(quads[i])) continue;
            if (!mir::raster::validExpansion(quads[i])) return MIR_BGFX_INVALID;
        }
        if ((atlasSlots >> quad.slot) & 1u) {
            const auto& page = slots[quad.slot];
            if (page.width % 2 || page.height % 2) return MIR_BGFX_INVALID;
        }
        const auto indexed = placement(quad);
        if (!indexed || split) {
            if (quad.slot != previousSlot || i == screenStart) ++rasterDraws;
            previousSlot = quad.slot;
            vertices += 6;
        }
        if (indexed) {
            ++indexedDraws;
            previousSlot = UINT32_MAX;
        }
    }
    if (pair) {
        previousSlot = UINT32_MAX;
        for (size_t i = 0; i < count; ++i) {
            const auto slot = mir::raster::rasterQuad(quads[i]).slot;
            if (previousSlot != slot) ++rasterDraws;
            previousSlot = slot;
            vertices += 6;
        }
    }
    if (rasterDraws + indexedDraws > bgfx::getCaps()->limits.maxDrawCalls) return MIR_BGFX_LIMIT;
    if (vertices && bgfx::getAvailTransientVertexBuffer(vertices, resources.layout) < vertices)
        return MIR_BGFX_LIMIT;

    bgfx::TransientVertexBuffer buffer;
    if (vertices) bgfx::allocTransientVertexBuffer(&buffer, vertices, resources.layout);
    bgfx::ViewId view = 0;
    auto configurePane = [&](uint16_t x, uint16_t y) {
        configureView(view, window, {x, y, pane.width, pane.height});
        bgfx::setViewRect(view, x, y, pane.width, pane.height);
        bgfx::touch(view);
    };
    uint32_t first = 0, written = 0;
    previousSlot = UINT32_MAX;
    const auto flush = [&] {
        if (first == written) return;
        bgfx::setVertexBuffer(0, &buffer, first, written - first);
        first = written;
        bgfx::setTexture(0, resources.sampler, slots[previousSlot].handle);
        bgfx::setState(mir::raster::drawState);
        bgfx::submit(view, resources.program);
    };
    const auto appendRaster = [&](const Quad& quad) {
        const auto slot = mir::raster::rasterQuad(quad).slot;
        if (previousSlot != slot) flush();
        previousSlot = slot;
        const auto data = [&] {
            if constexpr (std::is_same_v<Quad, mir_raster_quad>) {
                if ((atlasSlots >> quad.slot) & 1u) {
                    const auto& page = slots[quad.slot];
                    return mir::raster::vertices(quad, pane.width, pane.height, page.width, page.height);
                }
            }
            return mir::raster::vertices(mir::raster::submissionQuad(quad), pane.width, pane.height);
        }();
        std::memcpy(buffer.data + written * sizeof(mir::reference::Vertex), data.data(), sizeof(data));
        written += 6;
    };
    if (pair) {
        configurePane(0, 0);
        for (size_t i = 0; i < count; ++i) appendRaster(quads[i]);
        flush();
        previousSlot = UINT32_MAX;
        ++view;
        configurePane(window.width - pane.width, window.height - pane.height);
    } else {
        configureView(view, window, plan->clip);
        if (plane) bgfx::setViewClear(view, BGFX_CLEAR_COLOR, clear);
        if (plane && plane->pitch() != 0) {
            const auto matrix = plane->clipTransform(bgfx::getCaps()->homogeneousDepth);
            bgfx::setViewTransform(view, nullptr, matrix.data());
        }
        if ((!vertices && !indexedDraws) || screenStart == 0) bgfx::touch(view);
    }
    uint16_t scissor = UINT16_MAX;
    for (size_t i = 0; i < count; ++i) {
        if (i == screenStart) {
            flush();
            previousSlot = UINT32_MAX;
            configureView(++view, window, plan->clip);
            bgfx::setViewClear(view, BGFX_CLEAR_NONE);
        }
        const auto& quad = quads[i];
        if (!mir::raster::visible(quad)) continue;
        const auto& raster = mir::raster::rasterQuad(quad);
        const auto indexed = placement(raster);
        if (!indexed || split) appendRaster(quad);
        if (!indexed) continue;
        flush();
        if (split) {
            if (scissor == UINT16_MAX)
                scissor = bgfx::setScissor(overlay.x, overlay.y, overlay.width, overlay.height);
            else bgfx::setScissor(scissor);
        }
        renderer.indexed.slots[raster.slot].buffer->submit(view, resources, *indexed, pane.width, pane.height);
    }
    flush();
    record(window, *plan);
    renderer.finishFrame(indexedDraws, rasterDraws);
    return MIR_BGFX_OK;
}

} // namespace

#include "bgfx_terrain.hpp"
#include "bgfx_composition.hpp"

int mir::submitPlane(uint64_t owner, const PerspectiveFrame& frame, std::span<const mir_raster_quad> tiles) {
    if (!frame.key.generation || !frame.key.revision) return MIR_BGFX_INVALID;
    mir_bgfx_plan plan{};
    plan.generation = frame.key.generation;
    plan.scene_revision = frame.key.revision;
    plan.camera = frame.view.pose();
    plan.clip = {0, 0, frame.view.width(), frame.view.height()};
    return quadFrame(owner, &plan, tiles.data(), tiles.size(), {}, false, &frame.view);
}

int mir_bgfx_raster_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_raster_quad* quads, size_t count) {
    return quadFrame(owner, plan, quads, count);
}

int mir_bgfx_raster_atlas_frame(uint64_t owner, const mir_bgfx_plan* plan,
                                const mir_raster_quad* quads, size_t count, uint64_t atlasSlots) {
    return quadFrame(owner, plan, quads, count, atlasSlots);
}

int mir_bgfx_raster_pair(uint64_t owner, const mir_bgfx_plan* plan,
                         const mir_raster_quad* quads, size_t count, uint64_t atlasSlots) {
    return quadFrame(owner, plan, quads, count, atlasSlots, true);
}

int mir_bgfx_marker_frame(uint64_t owner, const mir_bgfx_plan* plan,
                          const mir_marker_quad* quads, size_t count) {
    return quadFrame(owner, plan, quads, count);
}

int mir::mvt::geometryFrame(uint64_t owner, const mir_bgfx_plan& plan, std::span<GeometrySubmission> tiles) {
    std::lock_guard lock(renderer.mutex);
    if (int status = renderer.check(owner)) return status;
    if (int status = renderer.checkPrimary(plan.generation)) return status;
    auto& window = renderer.windows.front();
    if (int status = validate(window, plan)) return status;
    if (tiles.empty() || tiles.size() > bgfx::getCaps()->limits.maxDrawCalls) return MIR_BGFX_LIMIT;
    for (const auto& tile : tiles) {
        std::array<float,16> transform;
        if (!IndexedBuffer::transform(tile.placement, window.width, window.height, transform))
            return MIR_BGFX_INVALID;
    }
    if (!renderer.geometry)
        renderer.geometry.emplace(TileLimits{32u << 20, 32u << 20}, 8u << 20, 8u << 20);
    auto& cache = *renderer.geometry;
    const auto fence = ++renderer.geometryFence;
    if (!cache.begin(owner, fence)) return MIR_BGFX_LIMIT;
    const auto& resources = renderer.resources;
    std::vector<const IndexedBuffer*> buffers;
    try {
        buffers.reserve(tiles.size());
        for (auto& tile : tiles) {
            if (!cache.find(tile.key) && !cache.store(tile.key, std::move(tile.tile), false)) break;
            const auto bytes = tile.batch ? tile.batch->bytes() : 0;
            auto* buffer = cache.acquire(tile.key, bytes, bytes, [&](const GeometryTile&) {
                return IndexedBuffer::create(*tile.batch, resources.layout);
            });
            if (!buffer) break;
            buffers.push_back(buffer);
        }
    } catch (const std::bad_alloc&) {
        buffers.clear();
    }
    const bool ready = buffers.size() == tiles.size();
    if (ready) {
        configureView(0, window, plan.clip);
        for (size_t i = 0; i < tiles.size(); ++i)
            buffers[i]->submit(0, resources, tiles[i].placement, window.width, window.height);
        record(window, plan);
    }
    renderer.finishFrame();
    cache.complete(owner, fence);
    return ready ? MIR_BGFX_OK : MIR_BGFX_LIMIT;
}
