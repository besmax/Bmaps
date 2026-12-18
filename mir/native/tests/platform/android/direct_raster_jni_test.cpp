/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_raster.h>
#include <algorithm>
#include <cassert>
#include <cmath>
#include <vector>

#define JNIEXPORT
#define JNICALL
constexpr int JNI_ABORT = 2;
using jint = int;
using jsize = int;
using jlong = int64_t;
using jfloat = float;
using jbyte = signed char;
using jobject = void*;
using jstring = const char*;
using jintArray = std::vector<int>*;
using jfloatArray = std::vector<float>*;
using jbyteArray = std::vector<jbyte>*;
using jlongArray = std::vector<jlong>*;
struct JNIEnv {
    template<class T> jsize GetArrayLength(T array) { return array->size(); }
    jlong* GetLongArrayElements(jlongArray array, void*) { return array->data(); }
    void ReleaseLongArrayElements(jlongArray, jlong*, int) {}
    void GetIntArrayRegion(jintArray a, int, int n, int* p) { std::copy_n(a->data(), n, p); }
    void GetFloatArrayRegion(jfloatArray a, int, int n, float* p) { std::copy_n(a->data(), n, p); }
    void GetByteArrayRegion(jbyteArray a, int, int n, jbyte* p) { std::copy_n(a->data(), n, p); }
    bool ExceptionCheck() { return false; }
};
struct ANativeWindow {} window;
int references, scenes;
ANativeWindow* ANativeWindow_fromSurface(JNIEnv*, jobject) { ++references; return &window; }
void ANativeWindow_release(ANativeWindow*) { assert(!scenes); --references; }
enum VkResult { VK_ERROR_DEVICE_LOST, VK_TIMEOUT, VK_NOT_READY, VK_ERROR_OUT_OF_DATE_KHR, VK_SUBOPTIMAL_KHR };
namespace mir::direct {
struct RasterBatch { static constexpr size_t capacity = 10000; };
struct VulkanScene {
    static inline int rejection, rotations;
    static inline bool lost, delayed;
    static inline std::vector<int> uploads;
    VulkanScene() { assert(++scenes == 1); }
    ~VulkanScene() { --scenes; }
    void start(ANativeWindow* w, bool validation, bool raster) {
        assert(w == &window && !validation && raster);
        if (lost) throw VK_ERROR_DEVICE_LOST;
    }
    static inline int flushed{};
    void flushUploads() { ++flushed; }
    int upload(uint32_t slot, uint16_t w, uint16_t h, const uint8_t* pixels) {
        if (lost) throw VK_ERROR_DEVICE_LOST;
        assert(w == 2 && h == 2);
        uploads.push_back(slot * 100 + pixels[15]);
        return rejection;
    }
    int frame(const mir_raster_quad* q, size_t count, uint64_t mask, mir_bgfx_clip clip) {
        if (rotations > 0) {
            --rotations;
            throw VK_ERROR_OUT_OF_DATE_KHR;
        }
        if (delayed) throw VK_TIMEOUT;
        if (lost) throw VK_ERROR_DEVICE_LOST;
        assert(clip.width == 30 && clip.height == 20);
        if (count) {
            assert(count == 1 && q->slot == 63 && mask == (uint64_t{1} << 63));
            assert(q->xy[7] == 4 && q->uv[4] == 1 && q->uv[7] == 1 && q->opacity == 128);
        }
        return MIR_BGFX_OK;
    }
};
}

#include "../../../src/platform/android/direct_raster_jni.cpp"

#define DIRECT(method) Java_bes_max_mir_graphics_MirDirectAndroidNative_##method
int main() {
    using Scene = mir::direct::VulkanScene;
    JNIEnv env;
    std::vector<jlong> output(1);
    auto start = [&](int backend) {
        return DIRECT(start)(&env, nullptr, &window, 10, 20, backend, "path", "token", &output);
    };
    assert(start(MIR_BGFX_GLES) != MIR_BGFX_OK && !references);
    Scene::lost = true;
    assert(start(MIR_BGFX_VULKAN) == MIR_BGFX_INIT && !references && !output[0]);
    Scene::lost = false;
    assert(!start(MIR_BGFX_VULKAN) && output[0]);
    const auto owner = output[0];
    assert(start(MIR_BGFX_VULKAN) == MIR_BGFX_BUSY);
    std::vector<jbyte> pixels(16, 1);
    auto upload = [&](int slot) { return DIRECT(upload)(&env, nullptr, owner, slot, 2, 2, &pixels); };
    assert(upload(64) == MIR_BGFX_LIMIT);
    assert(!upload(63) && !upload(2));
    pixels[15] = 2;
    assert(!upload(63));
    pixels[15] = 3;
    Scene::rejection = MIR_BGFX_LIMIT;
    assert(upload(63) == MIR_BGFX_LIMIT);
    Scene::rejection = 0;
    Scene::uploads.clear();
    auto resize = [&](int w) { return DIRECT(resize)(&env, nullptr, owner, w, 20); };
    assert(!resize(30));
    assert(Scene::flushed > 0);
    std::sort(Scene::uploads.begin(), Scene::uploads.end());
    assert((Scene::uploads == std::vector<int>{201, 6302}));
    std::vector<int> slots;
    std::vector<float> data;
    auto frame = [&](int w) {
        return DIRECT(frame)(&env, nullptr, owner, w, 20, &slots, &data, INT64_MIN);
    };
    assert(frame(10) == MIR_BGFX_STALE && !frame(30));
    Scene::rotations = 1;
    Scene::uploads.clear();
    assert(!frame(30) && Scene::uploads.size() == 2);
    Scene::delayed = true;
    assert(frame(30) == MIR_BGFX_BUSY);
    Scene::delayed = false;
    assert(!frame(30));
    slots.resize(mir::direct::RasterBatch::capacity + 1);
    data.resize(slots.size() * 9);
    assert(frame(30) == MIR_BGFX_INVALID);
    slots = {63};
    data.clear();
    assert(frame(30) == MIR_BGFX_INVALID);
    data = {0,0,4,0,4,4,0,4,0.5f};
    assert(!frame(30));
    data[0] = NAN;
    assert(frame(30) == MIR_BGFX_INVALID);
    data[0] = 0;
    Scene::rejection = MIR_BGFX_RESOURCES;
    assert(resize(40) == MIR_BGFX_RESOURCES);
    assert(frame(30) == MIR_BGFX_STALE && frame(40) == MIR_BGFX_STALE);
    assert(!DIRECT(stop)(&env, nullptr, owner) && !references);
    Scene::rejection = 0;
    Scene::uploads.clear();
    assert(!start(MIR_BGFX_VULKAN) && owner != output[0]);
    assert(resize(30) == MIR_BGFX_STALE && upload(2) == MIR_BGFX_STALE);
    assert(DIRECT(stop)(&env, nullptr, owner) == MIR_BGFX_STALE);
    assert(!DIRECT(resize)(&env, nullptr, output[0], 30, 20) && Scene::uploads.empty());
    Scene::lost = true;
    assert(DIRECT(frame)(&env, nullptr, output[0], 30, 20, &slots, &data, 0) != MIR_BGFX_OK);
    assert(!DIRECT(stop)(&env, nullptr, output[0]) && !references);
    Scene::lost = false;
    assert(!start(MIR_BGFX_VULKAN));
    Scene::lost = true;
    assert(DIRECT(upload)(&env, nullptr, output[0], 2, 2, 2, &pixels) == MIR_BGFX_INIT);
    assert(DIRECT(resize)(&env, nullptr, output[0], 30, 20) == MIR_BGFX_STALE);
    assert(!DIRECT(stop)(&env, nullptr, output[0]) && !references);
}
