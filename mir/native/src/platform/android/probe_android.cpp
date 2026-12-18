/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <android/native_window_jni.h>
#include <jni.h>
#include <mir/samples/probe.h>

namespace {

// The probe Activity serializes calls on the UI thread. Keep retired windows
// alive through shutdown, including the swapchain dropped on replacement.
ANativeWindow* primary = nullptr;
ANativeWindow* secondary = nullptr;
ANativeWindow* replacement = nullptr;

template<class Attach>
jint attach(JNIEnv* env, jobject surface, ANativeWindow*& slot, Attach operation) {
    if (slot) return MIR_PROBE_STATE;
    if (!surface) return MIR_PROBE_INVALID;
    auto* window = ANativeWindow_fromSurface(env, surface);
    if (!window) return MIR_PROBE_INVALID;
    int status = window == primary || window == secondary || window == replacement
        ? MIR_PROBE_INVALID : operation(window);
    if (status == 0) {
        slot = window;
    } else {
        ANativeWindow_release(window);
    }
    return status;
}

void release(ANativeWindow*& window) {
    if (window) ANativeWindow_release(window);
    window = nullptr;
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_ProbeNative_start(
    JNIEnv* env, jobject, jstring directory, jint backend, jobject surface, jint width, jint height
) {
    if (!directory || (backend != 1 && backend != 2)) return MIR_PROBE_INVALID;
    return attach(env, surface, primary, [&](ANativeWindow* window) -> int {
        const char* path = env->GetStringUTFChars(directory, nullptr);
        if (!path) return MIR_PROBE_IO;
        int status = mir_probe_start(path, backend, window, width, height);
        env->ReleaseStringUTFChars(directory, path);
        return status;
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_ProbeNative_add(JNIEnv* env, jobject, jobject surface, jint width, jint height) {
    return attach(env, surface, secondary, [&](ANativeWindow* window) {
        return mir_probe_add(window, width, height);
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_ProbeNative_replace(JNIEnv* env, jobject, jobject surface, jint width, jint height) {
    return attach(env, surface, replacement, [&](ANativeWindow* window) {
        return mir_probe_replace(window, width, height);
    });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_ProbeNative_frame(JNIEnv*, jobject) {
    return mir_probe_frame();
}

extern "C" JNIEXPORT void JNICALL
Java_bes_max_mir_sample_ProbeNative_stop(JNIEnv*, jobject) {
    mir_probe_stop();
    release(replacement);
    release(secondary);
    release(primary);
}

extern "C" JNIEXPORT void JNICALL
Java_bes_max_mir_sample_ProbeNative_loss(JNIEnv*, jobject) {
    mir_probe_loss();
}
