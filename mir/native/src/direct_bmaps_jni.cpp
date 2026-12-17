/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_bmaps_raster_jni.hpp"
#ifdef __ANDROID__
#include "direct_vulkan.hpp"
#include <android/native_window_jni.h>
#endif
#include <array>
#include <memory>
#include <optional>
#include <utility>

namespace {

using Window = std::unique_ptr<ANativeWindow, decltype(&ANativeWindow_release)>;
using Scene = mir::direct::VulkanScene;

struct Texture {
    uint16_t width{}, height{};
    std::vector<uint8_t> pixels;
};

struct Surface {
    Window window;
    jlong owner;
    jint width, height;
    std::array<Texture, 64> textures{};
    size_t resident{};
    std::optional<Scene> scene{};

    int recreate(jint w, jint h) {
        // Release the old swapchain before binding the same native window again.
        scene.reset();
        scene.emplace().start(window.get(), false, true);
        size_t pending = 0;
        for (uint32_t slot = 0; slot < textures.size(); ++slot) {
            const auto& texture = textures[slot];
            if (texture.pixels.empty()) continue;
            if (pending + texture.pixels.size() > 8 * 1024 * 1024) {
                scene->flushUploads();
                pending = 0;
            }
            pending += texture.pixels.size();
            if (int status = scene->upload(slot, texture.width, texture.height, texture.pixels.data())) {
                scene.reset();
                return status;
            }
        }
        if (pending) scene->flushUploads();
        width = w;
        height = h;
        return MIR_BGFX_OK;
    }
};

// Android serializes all callbacks on the UI thread.
std::unique_ptr<Surface> active;
jlong lastOwner{};

bool owns(jlong owner) {
    return active && active->owner == owner;
}

template<class Operation>
int withScene(jlong owner, Operation operation, bool retryable = true) {
    if (!owns(owner) || !active->scene) return MIR_BGFX_STALE;
    try {
        return operation(*active);
    } catch (VkResult result) {
        if (retryable && (result == VK_TIMEOUT || result == VK_NOT_READY)) return MIR_BGFX_BUSY;
        active->scene.reset();
        return MIR_BGFX_INIT;
    } catch (...) {
        active->scene.reset();
        return MIR_BGFX_RESOURCES;
    }
}

int startSurface(JNIEnv* env, jobject surface, jint width, jint height, jlong& output) try {
    Window window(ANativeWindow_fromSurface(env, surface), ANativeWindow_release);
    if (!window || env->ExceptionCheck()) return MIR_BGFX_INVALID;
    if (lastOwner == std::numeric_limits<jlong>::max()) return MIR_BGFX_LIMIT;
    std::unique_ptr<Surface> next(new Surface{std::move(window), lastOwner + 1, width, height});
    if (int status = next->recreate(width, height)) return status;
    output = lastOwner = next->owner;
    active = std::move(next);
    return MIR_BGFX_OK;
} catch (VkResult) {
    return MIR_BGFX_INIT;
} catch (...) {
    return MIR_BGFX_RESOURCES;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirDirectAndroidNative_start(
    JNIEnv* env, jobject, jobject surface, jint width, jint height, jint backend,
    jstring path, jstring token, jlongArray output) {
    if (active) return MIR_BGFX_BUSY;
    if (backend != MIR_BGFX_VULKAN) return MIR_BGFX_UNSUPPORTED;
    if (!surface || !mir::android::validDimensions(width, height) || !path || !token ||
        !output || env->GetArrayLength(output) != 1) return MIR_BGFX_INVALID;
    auto* response = env->GetLongArrayElements(output, nullptr);
    if (!response) return MIR_BGFX_IO;
    const int status = startSurface(env, surface, width, height, response[0]);
    env->ReleaseLongArrayElements(output, response, status ? JNI_ABORT : 0);
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirDirectAndroidNative_resize(
    JNIEnv*, jobject, jlong owner, jint width, jint height) {
    return withScene(owner, [&](Surface& surface) -> int {
        if (!mir::android::validDimensions(width, height)) return MIR_BGFX_INVALID;
        return surface.recreate(width, height);
    }, false);
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirDirectAndroidNative_upload(
    JNIEnv* env, jobject, jlong owner, jint slot, jint width, jint height, jbyteArray pixels) {
    return withScene(owner, [&](Surface& surface) -> int {
        if (slot < 0 || !mir::android::validDimensions(width, height) || !pixels) return MIR_BGFX_INVALID;
        if (static_cast<size_t>(slot) >= surface.textures.size()) return MIR_BGFX_LIMIT;
        const size_t bytes = env->GetArrayLength(pixels);
        if (uint64_t(width) * height * 4 != bytes) return MIR_BGFX_INVALID;
        auto& current = surface.textures[slot];
        const size_t resident = surface.resident - current.pixels.size() + bytes;
        if (bytes > 8 * 1024 * 1024 || resident > 128 * 1024 * 1024) return MIR_BGFX_LIMIT;
        Texture next{static_cast<uint16_t>(width), static_cast<uint16_t>(height), std::vector<uint8_t>(bytes)};
        env->GetByteArrayRegion(pixels, 0, bytes, reinterpret_cast<jbyte*>(next.pixels.data()));
        if (env->ExceptionCheck()) return MIR_BGFX_IO;
        if (int status = surface.scene->upload(slot, next.width, next.height, next.pixels.data())) return status;
        current = std::move(next);
        surface.resident = resident;
        return MIR_BGFX_OK;
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirDirectAndroidNative_frame(
    JNIEnv* env, jobject, jlong owner, jint width, jint height, jintArray slots, jfloatArray vertices, jlong atlasSlots) {
    return withScene(owner, [&](Surface& surface) -> int {
        if (width != surface.width || height != surface.height) return MIR_BGFX_STALE;
        if (!slots || static_cast<size_t>(env->GetArrayLength(slots)) > mir::direct::RasterBatch::capacity)
            return MIR_BGFX_INVALID;
        std::vector<mir_raster_quad> quads;
        if (int status = mir::android::readQuads(env, slots, vertices, quads)) return status;
        for (int attempt = 0; ; ++attempt) {
            try {
                return surface.scene->frame(quads.data(), quads.size(), static_cast<uint64_t>(atlasSlots),
                                            {0, 0, width, height});
            } catch (VkResult result) {
                if (attempt || (result != VK_ERROR_OUT_OF_DATE_KHR && result != VK_SUBOPTIMAL_KHR)) throw;
                if (int status = surface.recreate(width, height)) return status;
            }
        }
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirDirectAndroidNative_stop(JNIEnv*, jobject, jlong owner) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    active.reset();
    return MIR_BGFX_OK;
}
