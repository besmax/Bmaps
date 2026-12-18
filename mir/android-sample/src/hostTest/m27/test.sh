# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/../../../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
t=android-sample/src/hostTest/m27
sample=kotlin/bes/max/mir/sample
s=android-sample/src/main/$sample
c=mir-sample/src/commonMain/$sample
recovery=${POLICY_ROOT:-.}/mir-core/src/commonMain/kotlin/bes/max/mir/recovery
a=${ANDROID_ROOT:-.}/verification/android_restart
k=${KOTLIN_HOME:-/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc}
headers=${NDK_HOME:-$HOME/Library/Android/sdk/ndk/28.2.13676358}/toolchains/llvm/prebuilt/darwin-x86_64/sysroot/usr/include
mkdir "$out/android"
cp "$t/platform.hpp" "$out/android/native_window_jni.h"
for name in KHR EGL GLES3; do ln -s "$headers/$name" "$out/$name"; done
c++ -std=c++20 -DMIR_RASTER_SAMPLE=1 -Wall -Wextra -Werror -dynamiclib -I"$out" -Inative/include \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/darwin" native/src/platform/android/android_backend_jni.cpp \
    native/src/camera/camera.cpp native/src/camera/plane.cpp "$t/Fixture.cpp" -o "$out/libmir.dylib"
"$k/bin/kotlinc" "$recovery"/RendererRecovery*.kt "$c/ProbeMotion.kt" \
    "$s"/BackendSurfaceController.kt "$s"/DualController.kt "$s"/AndroidRendererHost.kt "$s"/SurfaceDriver.kt \
    "${RUN_SOURCE:-$s/M27Run.kt}" "$a/Surface.kt" "$t/M27Test.kt" -d "$out/checks.jar"
"$JAVA_HOME/bin/java" -Djava.io.tmpdir="$out" -Djava.library.path="$out" \
    -cp "$out/checks.jar:$k/lib/kotlin-stdlib.jar" bes.max.mir.sample.M27TestKt
