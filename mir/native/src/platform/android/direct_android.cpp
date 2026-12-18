/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../graphics/direct/direct_coordinator.hpp"
#include "../../graphics/direct/direct_device.hpp"
#include "../../graphics/direct/direct_vulkan.hpp"

#include <android/native_window_jni.h>
#include <memory>

namespace {
using Window = std::unique_ptr<ANativeWindow, decltype(&ANativeWindow_release)>;
mir::direct::Coordinator<mir::direct::VulkanDevice, mir::direct::VulkanScene, Window> host;
}

extern "C" JNIEXPORT jlong JNICALL
Java_bes_max_mir_sample_DirectActivity_startNative(JNIEnv* env, jobject, jobject surface,
                                                  jboolean validate, jboolean raster) {
    try {
        return host.attach(Window(ANativeWindow_fromSurface(env, surface), ANativeWindow_release), validate, raster);
    } catch (...) {
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_bes_max_mir_sample_DirectActivity_generationNative(JNIEnv*, jobject) {
    return host.generation();
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DirectActivity_frameNative(JNIEnv*, jobject, jlong handle, jlong generation, jboolean inject) {
    return host.frame(handle, generation, inject);
}

extern "C" JNIEXPORT void JNICALL
Java_bes_max_mir_sample_DirectActivity_stopNative(JNIEnv*, jobject, jlong handle) {
    host.detach(handle);
}

VkResult mir::direct::VulkanScene::sampleRaster() {
    constexpr uint8_t atlas[] = {255,0,0,255, 0,255,0,255, 0,0,255,255, 255,255,255,255};
    constexpr uint8_t grey[] = {128,128,128,255};
    if (upload(0, 2, 2, atlas) || upload(1, 1, 1, grey)) return VK_ERROR_INITIALIZATION_FAILED;
    const auto w = int(logicalExtent.width), h = int(logicalExtent.height);
    const auto quad = [=](uint32_t slot, float inset, uint8_t opacity) {
        const float x = w * inset, y = h * inset;
        return mir_raster_quad{slot, {x,y,w-x,y,w-x,h-y,x,h-y}, {0,0,1,0,1,1,0,1}, opacity};
    };
    const mir_raster_quad layers[] = {quad(0, 0, 255), quad(1, .3f, 128)};
    const int status = frame(layers, 2, 1, {w/10, h/10, w*8/10, h*8/10});
    return status ? VK_ERROR_INITIALIZATION_FAILED : VK_SUCCESS;
}
