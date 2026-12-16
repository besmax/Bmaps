/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <jni.h>
#include <mir/bgfx_coordinator.h>
#include <string>

struct ANativeWindow {};
inline ANativeWindow* ANativeWindow_fromSurface(JNIEnv*, jobject) { return new ANativeWindow; }
inline void ANativeWindow_release(ANativeWindow* window) { delete window; }

using EGLDisplay = int;
using EGLSurface = int;
using EGLint = int;
using GLint = int;
enum { EGL_NO_DISPLAY, EGL_DRAW, EGL_WIDTH, EGL_HEIGHT, GL_MAJOR_VERSION, GL_RED_BITS,
       GL_GREEN_BITS, GL_BLUE_BITS, GL_CURRENT_PROGRAM, GL_LINK_STATUS };
constexpr int EGL_NO_SURFACE = 0;
constexpr int GL_FALSE = 0;
inline int eglGetCurrentDisplay() { return 1; }
inline int eglGetCurrentSurface(int) { return 1; }
inline int eglQuerySurface(int, int, int, int* value) { *value = 100; return 1; }
inline void glGetIntegerv(int, int* value) { *value = 8; }
inline void glGetProgramiv(int, int, int* value) { *value = 1; }

extern "C" int mir_bgfx_arm(const char*, const char*);
