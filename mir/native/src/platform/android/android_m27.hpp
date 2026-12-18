/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_coordinator.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <string_view>

namespace mir::android {

inline bool projectProbe(mir_bgfx_plan& plan, int64_t input, double x, double y,
                         double scale, double degrees) {
    auto& camera = plan.camera;
    camera.timestamp_nanos = input;
    camera.pixels_per_unit = scale;
    camera.clockwise_degrees = degrees;
    const double cx = plan.clip.width * 0.5, cy = plan.clip.height * 0.5;
    // Solve the camera center that puts the fixed world origin on the M15 trajectory.
    if (mir_camera_unproject(&camera, {cx - x, cy - y}, &camera.center) != MIR_OK) return false;
    mir_screen_point point{};
    if (mir_camera_project(&camera, {}, &point) != MIR_OK) return false;
    plan.marker_x = static_cast<float>(cx + point.x);
    plan.marker_y = static_cast<float>(cy + point.y);
    plan.marker_radius = 10;
    return true;
}

class DisplayTimes {
public:
    int64_t next() {
        const auto display = eglGetCurrentDisplay();
        const auto surface = eglGetCurrentSurface(EGL_DRAW);
        if (display == EGL_NO_DISPLAY || surface == EGL_NO_SURFACE) return -1;
        if (display != display_ || surface != surface_) {
            display_ = display;
            surface_ = surface;
            enabled_ = enable();
        }
        EGLuint64KHR id = 0;
        if (!enabled_ || !next_(display_, surface_, &id) || id >= INT64_MAX) return -1;
        return static_cast<int64_t>(id);
    }

    bool advancedOnce(int64_t id) const {
        EGLuint64KHR after = 0;
        return id >= 0 && current() && next_(display_, surface_, &after) &&
               after == static_cast<EGLuint64KHR>(id + 1);
    }

    int64_t read(int64_t id) const {
        EGLnsecsANDROID value = EGL_TIMESTAMP_INVALID_ANDROID;
        constexpr EGLint name = EGL_DISPLAY_PRESENT_TIME_ANDROID;
        if (id < 0 || !current() || !read_(display_, surface_, id, 1, &name, &value)) return -1;
        return value;
    }

private:
    bool current() const {
        return enabled_ && eglGetCurrentDisplay() == display_ && eglGetCurrentSurface(EGL_DRAW) == surface_;
    }

    bool enable() {
        const char* extensions = eglQueryString(display_, EGL_EXTENSIONS);
        if (!extensions || std::string_view(extensions).find("EGL_ANDROID_get_frame_timestamps") ==
                               std::string_view::npos) return false;
        const auto supported = reinterpret_cast<PFNEGLGETFRAMETIMESTAMPSUPPORTEDANDROIDPROC>(
            eglGetProcAddress("eglGetFrameTimestampSupportedANDROID"));
        next_ = reinterpret_cast<PFNEGLGETNEXTFRAMEIDANDROIDPROC>(eglGetProcAddress("eglGetNextFrameIdANDROID"));
        read_ = reinterpret_cast<PFNEGLGETFRAMETIMESTAMPSANDROIDPROC>(
            eglGetProcAddress("eglGetFrameTimestampsANDROID"));
        return supported && next_ && read_ &&
               eglSurfaceAttrib(display_, surface_, EGL_TIMESTAMPS_ANDROID, EGL_TRUE) &&
               supported(display_, surface_, EGL_DISPLAY_PRESENT_TIME_ANDROID);
    }

    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLSurface surface_ = EGL_NO_SURFACE;
    PFNEGLGETNEXTFRAMEIDANDROIDPROC next_ = nullptr;
    PFNEGLGETFRAMETIMESTAMPSANDROIDPROC read_ = nullptr;
    bool enabled_ = false;
};

} // namespace mir::android
