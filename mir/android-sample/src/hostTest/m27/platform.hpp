/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once
#include <jni.h>
struct ANativeWindow {};
inline ANativeWindow* ANativeWindow_fromSurface(JNIEnv*, jobject) { return new ANativeWindow; }
inline void ANativeWindow_release(ANativeWindow* window) { delete window; }
extern "C" int mir_bgfx_arm(const char*, const char*);
