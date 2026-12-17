/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_vulkan.hpp"

#include <android/native_window_jni.h>
#include <memory>

namespace {
struct Session {
    std::unique_ptr<ANativeWindow, decltype(&ANativeWindow_release)> window{nullptr, ANativeWindow_release};
    mir::direct::VulkanScene scene;
};

// The isolated sample submits on the main thread. A token survives stale Activity callbacks.
std::unique_ptr<Session> active;
jlong serial = 0;
}

extern "C" JNIEXPORT jlong JNICALL
Java_bes_max_mir_sample_DirectActivity_startNative(JNIEnv* env, jobject, jobject surface, jboolean validate) {
    if (active || serial == INT64_MAX) return VK_ERROR_INITIALIZATION_FAILED;
    try {
        auto session = std::make_unique<Session>();
        session->window.reset(ANativeWindow_fromSurface(env, surface));
        if (!session->window) return VK_ERROR_SURFACE_LOST_KHR;
        session->scene.start(session->window.get(), validate);
        active = std::move(session);
        return ++serial;
    } catch (VkResult error) {
        return error < 0 ? error : VK_ERROR_INITIALIZATION_FAILED;
    } catch (...) {
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DirectActivity_frameNative(JNIEnv*, jobject, jlong handle) {
    if (!active || handle != serial) return VK_ERROR_SURFACE_LOST_KHR;
    return mir::direct::drawFrame(active->scene);
}

extern "C" JNIEXPORT void JNICALL
Java_bes_max_mir_sample_DirectActivity_stopNative(JNIEnv*, jobject, jlong handle) {
    if (handle == serial) active.reset();
}
