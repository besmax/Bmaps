/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "bgfx_revision_patch.hpp"
#include "bgfx_fatal.hpp"
#include "bgfx_owner.hpp"

#include <mutex>
#include <thread>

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
        resources.release();
        bgfx::shutdown();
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
        // reset resolves Count to the active format, which can differ from the requested BGRA8.
        auto resize = desc;
        resize.formatColor = bgfx::TextureFormat::Count;
        resize.formatDepthStencil = bgfx::TextureFormat::Count;
        bgfx::reset(resetFlags, &resize);
    }
    *slot = {++renderer.serial, slot->handle, uint16_t(width), uint16_t(height), slot->target};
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
    bgfx::frame();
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

int prepare(const Window& window, const mir_bgfx_plan& p, Frame& frame) {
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
        slot.scene = p.scene_revision;
        slot.revision = p.camera.revision;
        slot.timestamp = p.camera.timestamp_nanos;
    }
    bgfx::frame();
    return MIR_BGFX_OK;
}
