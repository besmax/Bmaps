/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <jni.h>
#include <mir/geometry/track.h>

namespace {

class Doubles {
public:
    Doubles(JNIEnv* env, jdoubleArray source)
        : env_(env), source_(source), size(env->GetArrayLength(source)),
          data(size ? env->GetDoubleArrayElements(source, nullptr) : nullptr) {}

    ~Doubles() {
        if (data) env_->ReleaseDoubleArrayElements(source_, data, JNI_ABORT);
    }

    Doubles(const Doubles&) = delete;
    Doubles& operator=(const Doubles&) = delete;

private:
    JNIEnv* env_;
    jdoubleArray source_;

public:
    const jsize size;
    jdouble* const data;
};

} // namespace

extern "C" JNIEXPORT jboolean JNICALL Java_bes_max_mir_MirJni_trackRender(JNIEnv* env, jobject,
        jdoubleArray coordinates, jintArray runs, jdoubleArray values, jdoubleArray stops,
        jint color, jdouble scale, jdouble angle, jdouble stroke, jint width, jint height, jbyteArray output) {
    if (!coordinates || !runs || !values || !stops || !output) return JNI_FALSE;
    const auto count = env->GetArrayLength(runs), bytes = env->GetArrayLength(output);
    if (!count || !bytes) return JNI_FALSE;
    Doubles xy(env, coordinates);
    if (!xy.data) return JNI_FALSE;
    Doubles samples(env, values);
    if (samples.size && !samples.data) return JNI_FALSE;
    Doubles ramp(env, stops);
    if (ramp.size && !ramp.data) return JNI_FALSE;
    auto starts = env->GetIntArrayElements(runs, nullptr);
    if (!starts) return JNI_FALSE;
    auto pixels = env->GetByteArrayElements(output, nullptr);
    const bool success = pixels && mir_track_render(xy.data, xy.size, starts, count,
        samples.data, samples.size, ramp.data, ramp.size, color, scale, angle, stroke,
        width, height, reinterpret_cast<uint8_t*>(pixels), bytes) == MIR_OK;
    if (pixels) env->ReleaseByteArrayElements(output, pixels, success ? 0 : JNI_ABORT);
    env->ReleaseIntArrayElements(runs, starts, JNI_ABORT);
    return success;
}

extern "C" JNIEXPORT jboolean JNICALL Java_bes_max_mir_MirJni_trackIndex(JNIEnv* env, jobject,
        jdoubleArray coordinates, jdoubleArray values, jdouble tolerance, jdoubleArray errors) {
    if (!coordinates || !values || !errors || env->IsSameObject(coordinates, errors) ||
        env->IsSameObject(values, errors)) return JNI_FALSE;
    Doubles xy(env, coordinates);
    if (!xy.data) return JNI_FALSE;
    Doubles samples(env, values);
    if (samples.size && !samples.data) return JNI_FALSE;
    const auto count = env->GetArrayLength(errors);
    auto output = env->GetDoubleArrayElements(errors, nullptr);
    if (!output) return JNI_FALSE;
    const bool success = mir_track_index(xy.data, xy.size, samples.data, samples.size,
        tolerance, output, count) == MIR_OK;
    env->ReleaseDoubleArrayElements(errors, output, success ? 0 : JNI_ABORT);
    return success;
}
