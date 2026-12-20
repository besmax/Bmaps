/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_raster.h>
#ifdef __ANDROID__
#include <jni.h>
#endif
#include <algorithm>
#include <cmath>
#include <utility>
#include <vector>

namespace mir::android {

inline bool validDimensions(jint width, jint height) {
    return width > 0 && width <= UINT16_MAX && height > 0 && height <= UINT16_MAX;
}

constexpr jsize fullStride = 9;
constexpr float unitUV[] = {0, 0, 1, 0, 1, 1, 0, 1};

struct QuadBuffer {
    std::vector<mir_raster_quad> quads;
    std::vector<jint> indices;
    std::vector<jfloat> data;

    int read(JNIEnv* env, jintArray slots, jfloatArray vertices);
};

inline int QuadBuffer::read(JNIEnv* env, jintArray slots, jfloatArray vertices) try {
    if (!slots || !vertices) return MIR_BGFX_INVALID;
    const jsize count = env->GetArrayLength(slots);
    if (count < 0 || count > 10000) return MIR_BGFX_INVALID;
    const auto length = env->GetArrayLength(vertices);
    const auto floatsPerQuad = length == count * fullStride ? fullStride : 17;
    if (length != count * floatsPerQuad) return MIR_BGFX_INVALID;
    if (!count) {
        quads.clear();
        return MIR_BGFX_OK;
    }

    indices.resize(count);
    data.resize(count * floatsPerQuad);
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
        for (int j = 0; j < 8; ++j)
            if (!std::isfinite(values[j])) return MIR_BGFX_INVALID;
        quad.slot = static_cast<uint32_t>(indices[i]);
        std::copy_n(values, 8, quad.xy);
        const float* uv = floatsPerQuad == fullStride ? unitUV : values + fullStride;
        for (int j = 0; j < 8; ++j) if (!(uv[j] >= 0 && uv[j] <= 1)) return MIR_BGFX_INVALID;
        std::copy_n(uv, 8, quad.uv);
        quad.opacity = static_cast<uint8_t>(std::lround(opacity * 255.f));
    }
    return MIR_BGFX_OK;
} catch (...) {
    return MIR_BGFX_RESOURCES;
}

inline int readQuads(JNIEnv* env, jintArray slots, jfloatArray vertices, std::vector<mir_raster_quad>& quads) {
    QuadBuffer buffer;
    const int status = buffer.read(env, slots, vertices);
    if (status == MIR_BGFX_OK) quads = std::move(buffer.quads);
    return status;
}

} // namespace mir::android
