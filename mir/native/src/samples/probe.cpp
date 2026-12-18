/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#if !defined(BGFX_CONFIG_MULTITHREADED) || BGFX_CONFIG_MULTITHREADED != 0
#error "Mir requires a single-threaded bgfx build"
#endif

#include "../graphics/bgfx/bgfx_owner.hpp"
#include <mir/samples/probe.h>
#include <mir/bgfx_shaders.hpp>
#include <bgfx/bgfx.h>

#include <cerrno>
#include <cstdlib>
#include <fcntl.h>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>

namespace {

constexpr char initName[] = "mir-probe.init";
constexpr char fatalName[] = "mir-probe.fatal";
constexpr int markerFlags = O_WRONLY | O_CREAT | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK;

struct Callbacks final : bgfx::CallbackI {
    int fatalFile = -1;

    void fatal(const char*, uint16_t, bgfx::Fatal::Enum code, const char*) override {
        if (code == bgfx::Fatal::DebugCheck) {
            constexpr char diagnostic[] = "Mir probe failed a bgfx debug check\n";
            (void)write(STDERR_FILENO, diagnostic, sizeof(diagnostic) - 1);
            std::abort();
        }
        // The descriptor stays open through shutdown. No logging, allocation or retries.
        const char record[] = { static_cast<char>('0' + code), '\n' };
        (void)pwrite(fatalFile, record, sizeof(record), 0);
        std::abort();
    }

    void traceVargs(const char*, uint16_t, const char*, va_list) override {}
    void screenShot(const char*, uint32_t, uint32_t, uint32_t, bgfx::TextureFormat::Enum,
                    const void*, uint32_t, bool) override {}
};

struct Probe {
    mir::BgfxLease lease;
    std::thread::id owner;
    Callbacks callbacks;
    int directory = -1;
    bool pending = false;
    bgfx::RendererType::Enum renderer = bgfx::RendererType::Count;
    bgfx::SwapChain primary;
    bgfx::FrameBufferHandle secondary = BGFX_INVALID_HANDLE;

    bool owned() const {
        return owner == std::this_thread::get_id();
    }

    bool beginStartup() {
        int fd = openat(directory, initName, markerFlags | O_TRUNC, 0600);
        if (fd < 0) return false;
        pending = true;
        bool written = write(fd, "1\n", 2) == 2;
        return close(fd) == 0 && written;
    }

    bool clearStartup() {
        if (pending && unlinkat(directory, initName, 0) != 0 && errno != ENOENT) return false;
        pending = false;
        return true;
    }

    void closeFiles() {
        clearStartup();
        if (callbacks.fatalFile >= 0) close(callbacks.fatalFile);
        close(directory);
        callbacks.fatalFile = -1;
        directory = -1;
        pending = false;
        owner = {};
        lease.release();
    }

    int initialize(const bgfx::SwapChain& surface) {
        if (!beginStartup()) {
            closeFiles();
            return MIR_PROBE_IO;
        }
        bgfx::Init init;
        init.type = renderer;
        init.fallback = false;
        init.swapChain = surface;
        init.callback = &callbacks;
        init.reset = BGFX_RESET_FLIP_AFTER_RENDER;
        if (!bgfx::init(init)) {
            closeFiles();
            return MIR_PROBE_RENDERER;
        }
        if (bgfx::getRendererType() != renderer) {
            bgfx::shutdown();
            closeFiles();
            return MIR_PROBE_RENDERER;
        }
        primary = surface;
        owner = std::this_thread::get_id();
        return 0;
    }

    void shutdown() {
        if (bgfx::isValid(secondary)) {
            bgfx::destroy(secondary);
            secondary = BGFX_INVALID_HANDLE;
        }
        bgfx::shutdown();
        primary = {};
    }
};

Probe probe;

bgfx::RendererType::Enum rendererType(int backend) {
    switch (backend) {
        case 0: return bgfx::RendererType::Noop;
        case 1: return bgfx::RendererType::Vulkan;
        case 2: return bgfx::RendererType::OpenGLES;
        case 3: return bgfx::RendererType::Metal;
        default: return bgfx::RendererType::Count;
    }
}

bool valid(bgfx::RendererType::Enum type, void* window, int width, int height) {
    return type != bgfx::RendererType::Count && (window || type == bgfx::RendererType::Noop)
        && width > 0 && width <= UINT16_MAX && height > 0 && height <= UINT16_MAX;
}

bgfx::SwapChain surface(void* window, int width, int height) {
    auto result = bgfx::Init{}.swapChain;
    result.nwh = window;
    result.width = width;
    result.height = height;
    return result;
}

void configureView(bgfx::ViewId view, const bgfx::SwapChain& target, uint32_t color) {
    bgfx::setViewRect(view, 0, 0, static_cast<uint16_t>(target.width), static_cast<uint16_t>(target.height));
    bgfx::setViewClear(view, BGFX_CLEAR_COLOR, color);
}

} // namespace

int mir_probe_start(const char* files_dir, int backend, void* window, int width, int height) {
    if (probe.directory >= 0) return MIR_PROBE_STATE;
    if (backend >= 1 && backend <= 3) {
        const auto shaders = mir::bgfx_shaders::fixture(static_cast<mir::bgfx_shaders::Backend>(backend - 1));
        if (shaders.vertex.empty() || shaders.fragment.empty()) return MIR_PROBE_UNSUPPORTED;
    }
    const auto type = rendererType(backend);
    if (!files_dir || !*files_dir || !valid(type, window, width, height)) return MIR_PROBE_INVALID;
    if (!probe.lease.acquire()) return MIR_PROBE_STATE;
    probe.directory = open(files_dir, O_RDONLY | O_DIRECTORY | O_CLOEXEC);
    if (probe.directory < 0) {
        probe.lease.release();
        return MIR_PROBE_IO;
    }
    probe.callbacks.fatalFile = openat(probe.directory, fatalName, markerFlags, 0600);
    struct stat status{};
    if (fstat(probe.callbacks.fatalFile, &status) != 0 || !S_ISREG(status.st_mode)) {
        probe.closeFiles();
        return MIR_PROBE_IO;
    }
    if (status.st_size != 0) {
        probe.closeFiles();
        return MIR_PROBE_BLOCKED;
    }
    probe.renderer = type;
    return probe.initialize(surface(window, width, height));
}

int mir_probe_add(void* window, int width, int height) {
    if (!probe.owned() || bgfx::isValid(probe.secondary)) return MIR_PROBE_STATE;
    if (!valid(probe.renderer, window, width, height) || (window && window == probe.primary.nwh)) {
        return MIR_PROBE_INVALID;
    }
    if (!(bgfx::getCaps()->supported & BGFX_CAPS_SWAP_CHAIN)) return MIR_PROBE_UNSUPPORTED;
    const auto target = surface(window, width, height);
    probe.secondary = bgfx::createFrameBuffer(target);
    if (!bgfx::isValid(probe.secondary)) return MIR_PROBE_RENDERER;
    bgfx::setViewFrameBuffer(1, probe.secondary);
    configureView(1, target, 0xe87528ff);
    return 0;
}

int mir_probe_replace(void* window, int width, int height) {
    if (!probe.owned()) return MIR_PROBE_STATE;
    if (!valid(probe.renderer, window, width, height)) return MIR_PROBE_INVALID;
    probe.shutdown();
    return probe.initialize(surface(window, width, height));
}

int mir_probe_frame(void) {
    if (!probe.owned()) return MIR_PROBE_STATE;
    configureView(0, probe.primary, 0x126bafff);
    bgfx::touch(0);
    if (bgfx::isValid(probe.secondary)) bgfx::touch(1);
    bgfx::frame();
    if (bgfx::getRendererType() != probe.renderer) return MIR_PROBE_RENDERER;
    return probe.clearStartup() ? 0 : MIR_PROBE_IO;
}

void mir_probe_stop(void) {
    if (!probe.owned()) return;
    probe.shutdown();
    probe.closeFiles();
}

void mir_probe_loss(void) {
    if (probe.owned()) {
        probe.callbacks.fatal(__FILE__, __LINE__, bgfx::Fatal::DeviceLost, "Injected device loss");
    }
}
