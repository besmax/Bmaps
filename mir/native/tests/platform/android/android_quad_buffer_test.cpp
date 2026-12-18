/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <algorithm>
#include <cassert>
#include <vector>

using jint = int;
using jsize = int;
using jfloat = float;
using jintArray = std::vector<int>*;
using jfloatArray = std::vector<float>*;

struct JNIEnv {
    template<class T> jsize GetArrayLength(T array) { return array->size(); }
    void GetIntArrayRegion(jintArray a, int, int n, int* p) { std::copy_n(a->data(), n, p); }
    void GetFloatArrayRegion(jfloatArray a, int, int n, float* p) { std::copy_n(a->data(), n, p); }
    bool ExceptionCheck() { return false; }
};

#include "../../../src/platform/android/android_raster_jni.hpp"

int main() {
    JNIEnv env;
    mir::android::QuadBuffer buffer;
    std::vector<int> slots(10000, 3);
    std::vector<float> vertices(90000, .5f);
    auto read = [&] { return buffer.read(&env, &slots, &vertices); };
    assert(read() == MIR_BGFX_OK);
    auto* storage = buffer.quads.data();
    assert(buffer.quads.size() == slots.size() && storage[9999].opacity == 128);
    slots.resize(1);
    vertices.resize(9);
    vertices[2] = 35.f;
    slots[0] = 7;
    assert(read() == MIR_BGFX_OK && buffer.quads.size() == 1);
    assert(buffer.quads.data() == storage && storage[0].xy[2] == 35.f && storage[0].slot == 7);
    vertices[3] = NAN;
    assert(read() == MIR_BGFX_INVALID);
    vertices.clear();
    slots.clear();
    assert(read() == MIR_BGFX_OK && buffer.quads.empty());
    slots.resize(10001);
    vertices.resize(90009);
    assert(read() == MIR_BGFX_INVALID);
}
