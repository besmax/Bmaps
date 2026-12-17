/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_vulkan_preflight.hpp"
#include <mir/bgfx_raster.h>

#include <android/native_window_jni.h>
#include <algorithm>
#include <cmath>
#include <limits>
#include <memory>
#include <optional>
#include <utility>
#include <vector>

namespace {

using Window = std::unique_ptr<ANativeWindow, decltype(&ANativeWindow_release)>;

struct RasterSurface {
    Window window;
    uint64_t owner, generation;
    int width, height;
};

// SurfaceHolder callbacks, uploads and submissions run on the Android UI thread.
std::optional<RasterSurface> active;

bool owns(jlong owner) {
    return active && active->owner == static_cast<uint64_t>(owner);
}

bool validDimensions(jint width, jint height) {
    return width > 0 && width <= UINT16_MAX && height > 0 && height <= UINT16_MAX;
}

int arm(JNIEnv* env, jstring path, jstring token) {
    const char* file = env->GetStringUTFChars(path, nullptr);
    if (!file) return MIR_BGFX_IO;
    const char* value = env->GetStringUTFChars(token, nullptr);
    const int status = value ? mir_bgfx_arm(file, value) : MIR_BGFX_IO;
    if (value) env->ReleaseStringUTFChars(token, value);
    env->ReleaseStringUTFChars(path, file);
    return status;
}

int startSurface(JNIEnv* env, jobject surface, jint width, jint height, jint backend,
                 jstring path, jstring token, uint64_t& owner) {
    Window window(ANativeWindow_fromSurface(env, surface), ANativeWindow_release);
    if (!window || env->ExceptionCheck()) return MIR_BGFX_INVALID;
    if (backend == MIR_BGFX_VULKAN && mir::android::probeVulkan(window.get(), width, height))
        return MIR_BGFX_INIT;
    if (const int status = arm(env, path, token)) return status;
    if (const int status = mir_bgfx_start(backend, window.get(), width, height, &owner)) return status;
    active.emplace(RasterSurface{std::move(window), owner, owner, width, height});
    return MIR_BGFX_OK;
}

constexpr jsize floatsPerQuad = 9;
constexpr float unitUV[] = {0, 0, 1, 0, 1, 1, 0, 1};

int readQuads(JNIEnv* env, jintArray slots, jfloatArray vertices, std::vector<mir_raster_quad>& quads) {
    if (!slots || !vertices) return MIR_BGFX_INVALID;
    const jsize count = env->GetArrayLength(slots);
    if (count > std::numeric_limits<jsize>::max() / floatsPerQuad ||
        env->GetArrayLength(vertices) != count * floatsPerQuad) return MIR_BGFX_INVALID;
    if (!count) return MIR_BGFX_OK;

    std::vector<jint> indices(count);
    std::vector<jfloat> data(count * floatsPerQuad);
    env->GetIntArrayRegion(slots, 0, count, indices.data());
    if (env->ExceptionCheck()) return MIR_BGFX_INVALID;
    env->GetFloatArrayRegion(vertices, 0, count * floatsPerQuad, data.data());
    if (env->ExceptionCheck()) return MIR_BGFX_INVALID;

    quads.resize(count);
    for (jsize i = 0; i < count; ++i) {
        auto& quad = quads[i];
        const float* values = data.data() + i * floatsPerQuad;
        const float opacity = values[8];
        if (indices[i] < 0 || !std::isfinite(opacity) || opacity < 0.f || opacity > 1.f)
            return MIR_BGFX_INVALID;
        quad.slot = static_cast<uint32_t>(indices[i]);
        std::copy_n(values, 8, quad.xy);
        std::copy_n(unitUV, 8, quad.uv);
        quad.opacity = static_cast<uint8_t>(std::lround(opacity * 255.f));
    }
    return MIR_BGFX_OK;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirBgfxAndroidNative_start(
    JNIEnv* env, jobject, jobject surface, jint width, jint height, jint backend,
    jstring path, jstring token, jlongArray output) {
    if (active) return MIR_BGFX_BUSY;
    if (!surface || !validDimensions(width, height) || !path || !token ||
        (backend != MIR_BGFX_VULKAN && backend != MIR_BGFX_GLES) ||
        !output || env->GetArrayLength(output) != 1) return MIR_BGFX_INVALID;

    // Reserve the response before startup so JNI allocation cannot strand a live owner.
    auto* response = env->GetLongArrayElements(output, nullptr);
    if (!response) return MIR_BGFX_IO;
    uint64_t owner = 0;
    const int status = startSurface(env, surface, width, height, backend, path, token, owner);
    if (!status) response[0] = static_cast<jlong>(owner);
    env->ReleaseLongArrayElements(output, response, status ? JNI_ABORT : 0);
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirBgfxAndroidNative_resize(
    JNIEnv*, jobject, jlong owner, jint width, jint height) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (!validDimensions(width, height)) return MIR_BGFX_INVALID;
    uint64_t next = 0;
    const int status = mir_bgfx_resize(active->owner, active->generation, width, height, &next);
    if (!status) {
        active->generation = next;
        active->width = width;
        active->height = height;
    }
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirBgfxAndroidNative_upload(
    JNIEnv* env, jobject, jlong owner, jint slot, jint width, jint height, jbyteArray pixels) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (slot < 0 || !validDimensions(width, height) || !pixels) return MIR_BGFX_INVALID;
    const auto bytes = env->GetArrayLength(pixels);
    if (uint64_t(width) * height * 4 != static_cast<uint64_t>(bytes)) return MIR_BGFX_INVALID;
    auto* data = env->GetByteArrayElements(pixels, nullptr);
    if (!data) return MIR_BGFX_IO;
    const int status = mir_bgfx_raster_upload(active->owner, active->generation, slot, width, height,
                                              reinterpret_cast<const uint8_t*>(data), bytes);
    env->ReleaseByteArrayElements(pixels, data, JNI_ABORT);
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirBgfxAndroidNative_frame(
    JNIEnv* env, jobject, jlong owner, jint width, jint height, jintArray slots, jfloatArray vertices, jlong atlasSlots) {
    if (!owns(owner) || width != active->width || height != active->height) return MIR_BGFX_STALE;
    std::vector<mir_raster_quad> quads;
    if (const int status = readQuads(env, slots, vertices, quads)) return status;
    mir_bgfx_plan plan{};
    plan.generation = active->generation;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1.0;
    plan.clip = {0, 0, width, height};
    return mir_bgfx_raster_atlas_frame(active->owner, &plan, quads.data(), quads.size(), static_cast<uint64_t>(atlasSlots));
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_bmaps_core_mapengine_MirBgfxAndroidNative_stop(JNIEnv*, jobject, jlong owner) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    const int status = mir_bgfx_stop(active->owner);
    if (!status) active.reset();
    return status;
}
