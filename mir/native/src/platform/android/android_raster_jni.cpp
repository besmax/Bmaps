/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_vulkan_preflight.hpp"
#include "android_raster_jni.hpp"

#include <android/native_window_jni.h>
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
    mir::android::QuadBuffer buffer;
};

// SurfaceHolder callbacks, uploads and submissions run on the Android UI thread.
std::optional<RasterSurface> active;

bool owns(jlong owner) {
    return active && active->owner == static_cast<uint64_t>(owner);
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
    active.emplace(RasterSurface{std::move(window), owner, owner, width, height, {}});
    return MIR_BGFX_OK;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_start(
    JNIEnv* env, jobject, jobject surface, jint width, jint height, jint backend,
    jstring path, jstring token, jlongArray output) {
    if (active) return MIR_BGFX_BUSY;
    if (!surface || !mir::android::validDimensions(width, height) || !path || !token ||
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
Java_bes_max_mir_graphics_MirBgfxAndroidNative_resize(
    JNIEnv*, jobject, jlong owner, jint width, jint height) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (!mir::android::validDimensions(width, height)) return MIR_BGFX_INVALID;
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
Java_bes_max_mir_graphics_MirBgfxAndroidNative_upload(
    JNIEnv* env, jobject, jlong owner, jint slot, jint width, jint height, jbyteArray pixels) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (slot < 0 || !mir::android::validDimensions(width, height) || !pixels) return MIR_BGFX_INVALID;
    const auto bytes = env->GetArrayLength(pixels);
    if (uint64_t(width) * height * 4 != static_cast<uint64_t>(bytes)) return MIR_BGFX_INVALID;
    auto* data = env->GetByteArrayElements(pixels, nullptr);
    if (!data) return MIR_BGFX_IO;
    const int status = mir_bgfx_raster_upload(active->owner, active->generation, slot, width, height,
                                              reinterpret_cast<const uint8_t*>(data), bytes);
    env->ReleaseByteArrayElements(pixels, data, JNI_ABORT);
    return status;
}

static jint submitFrame(JNIEnv* env, jlong owner, jint width, jint height, jintArray slots,
                        jfloatArray vertices, jlong atlasSlots, bool paired, jintArray packed = nullptr) {
    if (!owns(owner) || width != active->width || height != active->height) return MIR_BGFX_STALE;
    if (const int status = active->buffer.read(env, slots, vertices)) return status;
    const auto& quads = active->buffer.quads;
    mir_bgfx_plan plan{};
    plan.generation = active->generation;
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1.0;
    plan.clip = {0, 0, width, height};
    if (packed) {
        const auto size = env->GetArrayLength(packed);
        if (size > 6 + 7 * 49152) return MIR_BGFX_LIMIT;
        if (size > 45 || size % 5) {
            auto* data = env->GetIntArrayElements(packed, nullptr);
            if (!data) return MIR_BGFX_RESOURCES;
            const auto result = mir_bgfx_styled_frame(active->owner, &plan, quads.data(), quads.size(),
                                                       uint64_t(atlasSlots), data, size, paired);
            env->ReleaseIntArrayElements(packed, data, JNI_ABORT);
            return result;
        }
        jint words[45]{};
        env->GetIntArrayRegion(packed, 0, size, words);
        if (env->ExceptionCheck()) return MIR_BGFX_INVALID;
        return mir_bgfx_styled_frame(active->owner, &plan, quads.data(), quads.size(),
                                      uint64_t(atlasSlots), words, size, paired);
    }
    const auto submit = paired ? mir_bgfx_raster_pair : mir_bgfx_raster_atlas_frame;
    return submit(active->owner, &plan, quads.data(), quads.size(), static_cast<uint64_t>(atlasSlots));
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_frame(
    JNIEnv* env, jobject, jlong owner, jint width, jint height, jintArray slots, jfloatArray vertices, jlong atlasSlots) {
    return submitFrame(env, owner, width, height, slots, vertices, atlasSlots, false);
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_pairedFrame(
    JNIEnv* env, jobject, jlong owner, jint width, jint height, jintArray slots, jfloatArray vertices, jlong atlasSlots) {
    return submitFrame(env, owner, width, height, slots, vertices, atlasSlots, true);
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_stop(JNIEnv*, jobject, jlong owner) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    const int status = mir_bgfx_stop(active->owner);
    if (!status) active.reset();
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_indexedUpload(
    JNIEnv* env, jobject, jlong owner, jint slot, jbyteArray payload) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (!payload || slot < 0 || slot >= 64) return MIR_BGFX_INVALID;
    const auto length = env->GetArrayLength(payload);
    if (!length || length > 1048576) return MIR_BGFX_LIMIT;
    auto* bytes = env->GetByteArrayElements(payload, nullptr);
    if (!bytes) return MIR_BGFX_IO;
    const int status = mir_bgfx_indexed_upload(active->owner, active->generation, slot,
        reinterpret_cast<const uint8_t*>(bytes), length);
    env->ReleaseByteArrayElements(payload, bytes, JNI_ABORT);
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_indexedSplit(
    JNIEnv*, jobject, jlong owner, jboolean enabled) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    return mir_bgfx_indexed_split(active->owner, active->generation, enabled);
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_indexedStats(
    JNIEnv* env, jobject, jlong owner, jlongArray output) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (!output || env->GetArrayLength(output) != 4) return MIR_BGFX_INVALID;
    uint64_t values[4]{};
    const int status = mir_bgfx_indexed_stats(active->owner, active->generation, values, 4);
    if (status == MIR_BGFX_OK) {
        const jlong results[]{jlong(values[0]), jlong(values[1]), jlong(values[2]), jlong(values[3])};
        env->SetLongArrayRegion(output, 0, 4, results);
    }
    return status;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_graphics_MirBgfxAndroidNative_composedFrame(
    JNIEnv* env, jobject, jlong owner, jint width, jint height, jintArray slots, jfloatArray vertices,
    jlong atlasSlots, jintArray groups, jboolean paired) {
    if (!groups) return MIR_BGFX_INVALID;
    return submitFrame(env, owner, width, height, slots, vertices, atlasSlots, paired, groups);
}
