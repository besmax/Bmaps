/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_coordinator.hpp"
#include "android_vulkan_preflight.hpp"

#include <android/native_window_jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <cstdio>
#include <optional>

namespace {
using namespace mir::android;

const char* checkGles(int width, int height) {
    EGLDisplay display = eglGetCurrentDisplay();
    EGLSurface draw = eglGetCurrentSurface(EGL_DRAW);
    EGLint w = 0, h = 0;
    if (display == EGL_NO_DISPLAY || draw == EGL_NO_SURFACE ||
        !eglQuerySurface(display, draw, EGL_WIDTH, &w) || !eglQuerySurface(display, draw, EGL_HEIGHT, &h) ||
        w != width || h != height) return "unexpected EGL draw surface";

    GLint major = 0;
    glGetIntegerv(GL_MAJOR_VERSION, &major);
    if (major < 3) return "OpenGL ES 3 required";
    GLint red = 0, green = 0, blue = 0;
    glGetIntegerv(GL_RED_BITS, &red);
    glGetIntegerv(GL_GREEN_BITS, &green);
    glGetIntegerv(GL_BLUE_BITS, &blue);
    if (red < 8 || green < 8 || blue < 8) return "GLES color format below RGB8";

    // The pinned single-threaded renderer leaves the last reference draw's program bound.
    GLint program = 0, linked = GL_FALSE;
    glGetIntegerv(GL_CURRENT_PROGRAM, &program);
    if (program) glGetProgramiv(program, GL_LINK_STATUS, &linked);
    if (!linked) return "GLES reference program did not link or draw";
    return nullptr;
}

struct AndroidSurface {
    AndroidSurface(ANativeWindow* nativeWindow, int width, int height)
        : window(nativeWindow), initialWidth(width), initialHeight(height), scene(window, width, height) {}
    ~AndroidSurface() { ANativeWindow_release(window); }
    AndroidSurface(const AndroidSurface&) = delete;
    AndroidSurface& operator=(const AndroidSurface&) = delete;

    const char* probe() const { return probeVulkan(window, initialWidth, initialHeight); }

    Attempt start(Backend backend) {
        const Attempt started = scene.start(backend);
        if (started.outcome != Outcome::ready || backend != Backend::gles) return started;
        if (const char* issue = checkGles(initialWidth, initialHeight)) {
            const Attempt teardown = stop();
            return teardown.outcome == Outcome::ready ? Attempt{Outcome::recoverable, issue} : teardown;
        }
        return started;
    }

    Attempt stop() { return scene.stop(); }

    ANativeWindow* window;
    int initialWidth, initialHeight;
    AndroidCoordinator scene;
};

// Sample SurfaceHolder callbacks and frame ticks are serialized on the Android UI thread.
std::optional<AndroidSurface> active;

bool owns(jlong owner) {
    return owner && active && static_cast<uint64_t>(owner) == active->scene.owner();
}
} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_bes_max_mir_sample_BackendNative_start(JNIEnv* env, jobject, jint mode, jboolean inject,
    jobject surface, jint width, jint height, jlongArray ownerOut) {
    if (active) return env->NewStringUTF("selected=none reason=coordinator busy");
    if (mode < 0 || mode > 2 || !surface || width <= 0 || height <= 0 ||
        !ownerOut || env->GetArrayLength(ownerOut) != 1)
        return env->NewStringUTF("selected=none reason=invalid startup arguments");
    auto* window = ANativeWindow_fromSurface(env, surface);
    if (!window) return env->NewStringUTF("selected=none reason=invalid Android surface");

    active.emplace(window, width, height);
    const auto result = selectBackend(static_cast<Mode>(mode), inject, *active);
    const jlong owner = static_cast<jlong>(active->scene.owner());
    const char* names[] = {"none", "Vulkan", "GLES"};
    char diagnostic[512];
    std::snprintf(diagnostic, sizeof(diagnostic), "selected=%s Vulkan=%s GLES=%s",
                  names[static_cast<int>(result.selected)], result.vulkanReason, result.glesReason);
    auto message = env->NewStringUTF(diagnostic);
    if (message && result.selected != Backend::none) env->SetLongArrayRegion(ownerOut, 0, 1, &owner);
    if (env->ExceptionCheck() && owner) active->stop();
    if (!active->scene.owner()) active.reset();
    return message;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_resize(JNIEnv*, jobject, jlong owner, jint width, jint height) {
    return owns(owner) ? active->scene.resize(width, height) : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_frame(JNIEnv*, jobject, jlong owner) {
    return owns(owner) ? active->scene.frame() : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_stop(JNIEnv*, jobject, jlong owner) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    const auto result = active->stop();
    if (result.outcome != Outcome::ready) return MIR_BGFX_BUSY;
    active.reset();
    return 0;
}
