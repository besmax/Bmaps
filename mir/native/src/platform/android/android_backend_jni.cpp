/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_dual.hpp"
#include "android_vulkan_preflight.hpp"

#include <android/native_window_jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#ifdef EGL_VERSION_1_0
#include "android_m27.hpp"
#if defined(MIR_RASTER_SAMPLE)
#include <mir/samples/raster_sample.h>
#endif
#endif
#include <chrono>
#include <cstdio>
#include <memory>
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

using Window = std::unique_ptr<ANativeWindow, decltype(&ANativeWindow_release)>;
constexpr int retryGles = -1;
constexpr int secondaryUnavailable = -2;

bool readScene(JNIEnv* env, jlongArray source, MapScene& scene) {
    jlong values[7];
    if (!source || env->GetArrayLength(source) != 7) return false;
    env->GetLongArrayRegion(source, 0, 7, values);
    if (env->ExceptionCheck()) return false;
    scene = {values[0], values[1], values[2], values[3], values[4], values[5], values[6]};
    return scene.revision > 0 && scene.inset >= 0 && scene.inset <= 16384;
}

struct AndroidSurface {
    AndroidSurface(ANativeWindow* nativeWindow, int width, int height)
        : window(nativeWindow), initialWidth(width), initialHeight(height), scene(window, width, height) {}
    ~AndroidSurface() { ANativeWindow_release(window); }
    AndroidSurface(const AndroidSurface&) = delete;
    AndroidSurface& operator=(const AndroidSurface&) = delete;

    const char* probe() const { return probeVulkan(window, initialWidth, initialHeight); }

    Attempt start(Backend backend) {
        const Attempt started = scene.start(backend, initial ? &*initial : nullptr);
        if (started.outcome != Outcome::ready || backend != Backend::gles) return started;
        if (const char* issue = checkGles(initialWidth, initialHeight)) {
            const Attempt teardown = stop();
            return teardown.outcome == Outcome::ready ? Attempt{Outcome::recoverable, issue} : teardown;
        }
        return started;
    }

    Attempt stop() { return scene.stop(); }

    int add(Window next, int width, int height) {
        if (secondary) return MIR_BGFX_BUSY;
        if (!next || next.get() == window) return MIR_BGFX_INVALID;
        if (selected == Backend::vulkan && probeVulkan(next.get(), width, height)) return retryGles;
        const int code = dual.add(next.get(), width, height);
        if (!code) secondary = std::move(next);
        if (code == MIR_BGFX_UNSUPPORTED || code == MIR_BGFX_INIT || code == MIR_BGFX_RESOURCES)
            return selected == Backend::vulkan ? retryGles : secondaryUnavailable;
        return code;
    }

    int remove() {
        const int code = dual.remove();
        if (!code) secondary.reset();
        return code;
    }

    ANativeWindow* window;
    int initialWidth, initialHeight;
    AndroidCoordinator scene;
    AndroidDual dual{scene};
    Window secondary{nullptr, ANativeWindow_release};
    Backend selected = Backend::none;
    std::optional<MapScene> initial;
#ifdef EGL_VERSION_1_0
    DisplayTimes times;
    int64_t pendingId = -1;
    int64_t earliest = 0;
    int polls = 0;
    bool presented = false;
#endif

    void retireTiming() {
#ifdef EGL_VERSION_1_0
        pendingId = -1;
        earliest = 0;
        polls = 0;
        presented = false;
        times = {};
#endif
    }

    template<class Submit>
    int submit(Submit draw) {
#ifdef EGL_VERSION_1_0
        if (selected == Backend::gles && !presented && !secondary) {
            using namespace std::chrono;
            const auto now = duration_cast<nanoseconds>(steady_clock::now().time_since_epoch()).count();
            if (pendingId >= 0) {
                const auto shown = times.read(pendingId);
                if (shown >= earliest && shown <= now) presented = true;
                if (shown != EGL_TIMESTAMP_PENDING_ANDROID || ++polls >= 32) pendingId = -1;
            }
            if (!presented && pendingId < 0) {
                const auto id = times.next();
                const int code = draw();
                if (!code && times.advancedOnce(id)) {
                    pendingId = id;
                    earliest = now;
                    polls = 0;
                }
                return code;
            }
        }
#endif
        return draw();
    }
};

// Sample SurfaceHolder callbacks and frame ticks are serialized on the Android UI thread.
std::optional<AndroidSurface> active;

bool owns(jlong owner) {
    return owner && active && static_cast<uint64_t>(owner) == active->scene.owner();
}

struct Startup {
    AndroidSurface& surface;
    JNIEnv* env;
    jstring path;
    jstring token;

    const char* probe() const { return surface.probe(); }
    Attempt stop() { return surface.stop(); }

    Attempt start(Backend backend) {
        const char* file = env->GetStringUTFChars(path, nullptr);
        if (!file) return {Outcome::terminal, "missing breadcrumb path"};
        const char* id = env->GetStringUTFChars(token, nullptr);
        const int code = id ? mir_bgfx_arm(file, id) : MIR_BGFX_INVALID;
        if (id) env->ReleaseStringUTFChars(token, id);
        env->ReleaseStringUTFChars(path, file);
        if (code) return {Outcome::terminal, "cannot arm fatal breadcrumb"};
        return surface.start(backend);
    }
};

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_bes_max_mir_sample_BackendNative_presented(JNIEnv*, jobject, jlong owner) {
#ifdef EGL_VERSION_1_0
    return owns(owner) && active->presented;
#else
    (void)owner;
    return false;
#endif
}

extern "C" JNIEXPORT jstring JNICALL
Java_bes_max_mir_sample_BackendNative_start(JNIEnv* env, jobject, jint mode, jboolean inject,
    jobject surface, jint width, jint height, jlongArray scene, jstring path, jstring token, jlongArray output) {
    if (active) return env->NewStringUTF("selected=none reason=coordinator busy");
    // Only the policy can retry. Each JNI call represents one persisted attempt.
    if ((mode != 1 && mode != 2) || !surface || width <= 0 || height <= 0 ||
        !path || !token || !output || env->GetArrayLength(output) != 2)
        return env->NewStringUTF("selected=none reason=invalid startup arguments");
    MapScene initial{};
    if (scene && !readScene(env, scene, initial))
        return env->ExceptionCheck() ? nullptr : env->NewStringUTF("selected=none reason=invalid scene");
    auto* window = ANativeWindow_fromSurface(env, surface);
    if (!window) return env->NewStringUTF("selected=none reason=invalid Android surface");

    active.emplace(window, width, height);
    if (scene) active->initial = initial;
    Startup startup{*active, env, path, token};
    const auto result = selectBackend(static_cast<Mode>(mode), inject, startup);
    active->selected = result.selected;
    const jlong owner = static_cast<jlong>(active->scene.owner());
    const char* names[] = {"none", "Vulkan", "GLES"};
    char diagnostic[512];
    std::snprintf(diagnostic, sizeof(diagnostic), "selected=%s Vulkan=%s GLES=%s",
                  names[static_cast<int>(result.selected)], result.vulkanReason, result.glesReason);
    auto message = env->ExceptionCheck() ? nullptr : env->NewStringUTF(diagnostic);
    const jlong status = result.selected != Backend::none ? 0 : (result.recoverable ? 1 : 2);
    const jlong values[] = {owner, status};
    if (message) env->SetLongArrayRegion(output, 0, 2, values);
    if (env->ExceptionCheck() && owner) active->stop();
    if (!active->scene.owner()) active.reset();
    return message;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DualNative_add(JNIEnv* env, jobject, jlong owner, jobject surface, jint w, jint h) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    if (!surface || w <= 0 || h <= 0) return MIR_BGFX_INVALID;
    active->retireTiming();
    return active->add(Window(ANativeWindow_fromSurface(env, surface), ANativeWindow_release), w, h);
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DualNative_remove(JNIEnv*, jobject, jlong owner) {
    return owns(owner) ? active->remove() : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DualNative_resizeSecondary(JNIEnv*, jobject, jlong owner, jint w, jint h) {
    return owns(owner) ? active->dual.resizeSecondary(w, h) : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_DualNative_frame(JNIEnv* env, jobject, jlong owner, jlongArray first, jlongArray second) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    MapScene primary{}, secondary{};
    if (!readScene(env, first, primary) || (second && !readScene(env, second, secondary)))
        return MIR_BGFX_INVALID;
    return active->submit([&] { return active->dual.frame(primary, second ? &secondary : nullptr); });
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_resize(JNIEnv*, jobject, jlong owner, jint width, jint height) {
    if (owns(owner)) active->retireTiming();
    return owns(owner) ? active->scene.resize(width, height) : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_frame(JNIEnv*, jobject, jlong owner) {
    return owns(owner) ? active->submit([] { return active->scene.frame(); }) : MIR_BGFX_STALE;
}

extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_BackendNative_stop(JNIEnv*, jobject, jlong owner) {
    if (!owns(owner)) return MIR_BGFX_STALE;
    const auto result = active->stop();
    if (result.outcome != Outcome::ready) return MIR_BGFX_BUSY;
    active.reset();
    return 0;
}

#ifdef EGL_VERSION_1_0
extern "C" JNIEXPORT jint JNICALL
Java_bes_max_mir_sample_M27Native_frame(JNIEnv* env, jobject, jlong owner, jlong revision, jlong input,
    jint width, jint height, jfloat x, jfloat y, jdouble scale, jdouble degrees,
    jboolean measure, jboolean gpu, jboolean base, jint scene, jfloatArray marker, jlongArray frameId) {
    if (!owns(owner) || active->secondary) return MIR_BGFX_STALE;
    if (revision <= 0 || input <= 0 || !marker || !frameId || env->GetArrayLength(marker) != 2 ||
        env->GetArrayLength(frameId) != 2) return MIR_BGFX_INVALID;
    auto plan = active->scene.primaryPlan({revision, 0, 0, 0, 0, 0, 0xffffff});
    plan.revision_patch = scene ? 0u : 1u;
    plan.gpu_marker = gpu ? 1u : 0u;
    plan.base_marker = base ? 1u : 0u;
    if (width != plan.clip.width || height != plan.clip.height) return MIR_BGFX_STALE;
    if (!projectProbe(plan, input, x, y, scale, degrees)) return MIR_BGFX_INVALID;
    const auto id = measure && active->selected == Backend::gles ? active->times.next() : -1;
    int code;
    if (scene) {
#if defined(MIR_RASTER_SAMPLE)
        code = scene == 1 ? mir_raster_sample(owner, &plan) : mir_marker_sample(owner, &plan, scene);
#else
        return MIR_BGFX_INVALID;
#endif
    } else {
        code = mir_bgfx_frame(owner, &plan, 1);
    }
    if (code) return code;
    const jlong confirmed = active->times.advancedOnce(id) ? id : -1;
    const jfloat center[] = {plan.marker_x, plan.marker_y};
    env->SetFloatArrayRegion(marker, 0, 2, center);
    const jlong identity[]{confirmed, static_cast<jlong>(plan.generation)};
    env->SetLongArrayRegion(frameId, 0, 2, identity);
    return MIR_BGFX_OK;
}

extern "C" JNIEXPORT jlong JNICALL
Java_bes_max_mir_sample_M27Native_present(JNIEnv*, jobject, jlong owner, jlong id) {
    return owns(owner) ? active->times.read(id) : -1;
}
#endif
