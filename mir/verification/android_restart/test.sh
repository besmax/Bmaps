#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
fixtures=verification/android_restart
sample=kotlin/bes/max/mir/sample
android=android-sample/src/main/$sample
recovery=${POLICY_ROOT:-.}/mir-core/src/commonMain/kotlin/bes/max/mir/recovery
include=${COORDINATOR_ROOT:-.}/native/include
kotlin_home=${KOTLIN_HOME:-/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc}
for stub in android/native_window_jni.h EGL/egl.h GLES3/gl3.h; do
    mkdir -p "$out/$(dirname "$stub")"
    echo '#include "platform.hpp"' >"$out/$stub"
done
c++ -std=c++17 -Wall -Wextra -Werror -dynamiclib -I"$out" -I"$fixtures" -I"$include" \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/darwin" \
    native/src/platform/android/android_backend_jni.cpp "$fixtures/coordinator.cpp" -o "$out/libmir.dylib"
"$kotlin_home/bin/kotlinc" "$recovery"/RendererRecovery*.kt "$android"/BackendSurfaceController.kt \
    "$android"/DualController.kt "$android"/AndroidRendererHost.kt "$android"/SurfaceDriver.kt \
    "$fixtures"/*.kt -d "$out/checks.jar"
"$JAVA_HOME/bin/java" -Djava.io.tmpdir="$out" -Djava.library.path="$out" \
    -cp "$out/checks.jar:$kotlin_home/lib/kotlin-stdlib.jar" bes.max.mir.sample.AndroidRestartTestKt
