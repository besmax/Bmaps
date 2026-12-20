/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <android/native_window_jni.h>
#include <mir/raster_sample.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <cassert>
#include <chrono>
#include <cstring>

namespace {
mir_bgfx_plan last{};
int fault, starts, submissions;
uint64_t token, generation;
EGLuint64KHR nextId = 30;
EGLnsecsANDROID evidence = EGL_TIMESTAMP_PENDING_ANDROID;
bool armed, enabled;
int raster;
}

// Simulated EGL timestamps must share the native submission clock. JVM nanoTime has a separate epoch on macOS.
extern "C" JNIEXPORT jlong JNICALL
Java_bes_max_mir_sample_Fixture_nativeTime(JNIEnv*, jobject) {
    using namespace std::chrono;
    return duration_cast<nanoseconds>(steady_clock::now().time_since_epoch()).count();
}

extern "C" JNIEXPORT jdoubleArray JNICALL
Java_bes_max_mir_sample_Fixture_state(JNIEnv* env, jobject, jint mode, jlong time) {
    fault = mode;
    evidence = time;
    mir_screen_point fixed{};
    if (submissions) assert(mir_camera_project(&last.camera, {}, &fixed) == MIR_OK);
    const jdouble values[] = {
        double(last.camera.timestamp_nanos), last.marker_x, last.marker_y, last.marker_radius,
        last.camera.pixels_per_unit, last.camera.clockwise_degrees, fixed.x, fixed.y,
        double(last.clip.width), double(last.clip.height), double(last.generation),
        double(starts), double(submissions), double(last.camera.revision), double(last.revision_patch), double(last.gpu_marker), double(last.base_marker), double(raster),
    };
    auto result = env->NewDoubleArray(18);
    env->SetDoubleArrayRegion(result, 0, 18, values);
    return result;
}

namespace mir::android {
const char* probeVulkan(ANativeWindow*, int, int) { return fault == 1 ? "unavailable" : nullptr; }
}

extern "C" int mir_bgfx_arm(const char* path, const char* id) {
    assert(*path && std::strstr(id, "mir26:"));
    armed = true;
    return 0;
}

int mir_bgfx_start(int, void*, int, int, uint64_t* owner) {
    assert(armed);
    armed = enabled = false;
    starts++;
    *owner = generation = ++token;
    return 0;
}
int mir_bgfx_resize(uint64_t, uint64_t old, int, int, uint64_t* out) {
    assert(old == generation);
    *out = generation = ++token;
    return 0;
}
static int recordFrame(const mir_bgfx_plan* plan, size_t count) {
    assert(count == 1 && plan->generation == generation);
    if (fault == 5) return MIR_BGFX_STALE;
    if (fault == 2 || fault == 6) return MIR_BGFX_RESOURCES;
    nextId += fault == 3 ? 2 : 1;
    last = *plan;
    submissions++;
    return 0;
}
int mir_bgfx_frame(uint64_t, const mir_bgfx_plan* plan, size_t count) {
    raster = false;
    return recordFrame(plan, count);
}
int mir_raster_sample(uint64_t owner, const mir_bgfx_plan* plan) {
    assert(owner && plan->revision_patch == 0);
    raster = true;
    return recordFrame(plan, 1);
}
extern "C" int mir_marker_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode) {
    assert(owner && !plan->revision_patch && mode >= 2 && mode <= 6);
    raster = mode;
    return recordFrame(plan, 1);
}
int mir_bgfx_stop(uint64_t) { return fault == 6 || fault == 7 ? MIR_BGFX_THREAD : MIR_BGFX_OK; }
int mir_bgfx_add(uint64_t, void*, int, int, uint64_t*) { return MIR_BGFX_INVALID; }
int mir_bgfx_remove(uint64_t, uint64_t) { return MIR_BGFX_INVALID; }

EGLDisplay eglGetCurrentDisplay() { return reinterpret_cast<EGLDisplay>(1); }
EGLSurface eglGetCurrentSurface(EGLint) { return reinterpret_cast<EGLSurface>(2); }
EGLBoolean eglQuerySurface(EGLDisplay, EGLSurface, EGLint key, EGLint* value) {
    if (key == EGL_TIMESTAMPS_ANDROID) *value = enabled;
    else if (key == EGL_WIDTH) *value = last.clip.width;
    else if (key == EGL_HEIGHT) *value = last.clip.height;
    else return EGL_FALSE;
    return EGL_TRUE;
}
void glGetIntegerv(GLenum, GLint* value) { *value = 8; }
void glGetProgramiv(GLuint, GLenum, GLint* value) { *value = 1; }
const char* eglQueryString(EGLDisplay, EGLint) {
    return fault == 4 ? "" : "EGL_ANDROID_get_frame_timestamps";
}
EGLBoolean eglSurfaceAttrib(EGLDisplay, EGLSurface, EGLint name, EGLint value) {
    assert(name == EGL_TIMESTAMPS_ANDROID && value == EGL_TRUE);
    enabled = true;
    return EGL_TRUE;
}
static EGLBoolean nextFrame(EGLDisplay, EGLSurface, EGLuint64KHR* id) {
    *id = nextId;
    return EGL_TRUE;
}
static EGLBoolean supported(EGLDisplay, EGLSurface, EGLint name) {
    return name == EGL_DISPLAY_PRESENT_TIME_ANDROID;
}
static EGLBoolean timestamps(EGLDisplay, EGLSurface, EGLuint64KHR id, EGLint count,
                             const EGLint* names, EGLnsecsANDROID* values) {
    assert(enabled && count == 1 && *names == EGL_DISPLAY_PRESENT_TIME_ANDROID && id < nextId);
    *values = evidence;
    return EGL_TRUE;
}
using Proc = void (*)();
Proc eglGetProcAddress(const char* name) {
    if (!std::strcmp(name, "eglGetNextFrameIdANDROID")) return reinterpret_cast<Proc>(nextFrame);
    if (!std::strcmp(name, "eglGetFrameTimestampSupportedANDROID")) return reinterpret_cast<Proc>(supported);
    if (!std::strcmp(name, "eglGetFrameTimestampsANDROID")) return reinterpret_cast<Proc>(timestamps);
    return nullptr;
}
