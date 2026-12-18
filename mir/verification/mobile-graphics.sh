#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
kotlin=${KOTLIN_HOME:-"/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc"}
ndk=${ANDROID_NDK_HOME:-"${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/$(awk -F '"' '/^android-ndk =/ {print $2}' gradle/libs.versions.toml)"}
for folder in vulkan vk_video; do
    ln -s "$ndk"/toolchains/llvm/prebuilt/*/sysroot/usr/include/"$folder" "$work/$folder"
done
c++ -std=c++20 -Wall -Wextra -Werror -UNDEBUG -Inative/include -I"$work" \
    native/tests/graphics/direct/direct_vulkan_test.cpp -o "$work/direct_vulkan"
"$work/direct_vulkan"
c++ -std=c++20 -Wall -Wextra -Werror -UNDEBUG -Inative/include \
    native/tests/platform/android/direct_raster_jni_test.cpp -o "$work/direct_raster_jni"
"$work/direct_raster_jni"
c++ -std=c++20 -Wall -Wextra -Werror -UNDEBUG -Inative/include -I"$work" \
    native/tests/graphics/direct/direct_coordinator_test.cpp -o "$work/direct_coordinator"
"$work/direct_coordinator"
for test in backend coordinator dual surface_requirements; do
    c++ -std=c++17 -Wall -Wextra -Werror -UNDEBUG -Inative/include -I"$work" \
        native/tests/platform/android/android_${test}_test.cpp -o "$work/$test"
    "$work/$test"
done
if [ "$(uname)" = Darwin ]; then
    for test in MetalSceneRunTest MetalDualSceneRunTest; do
        set -- iosApp/MetalSceneRun.m
        if [ "$test" = MetalDualSceneRunTest ]; then set -- "$@" iosApp/MetalDualSceneRun.m; fi
        xcrun --sdk macosx clang -fobjc-arc -Wall -Wextra -Werror -UNDEBUG -Inative/include \
            -framework Foundation -framework QuartzCore -framework CoreGraphics \
            "iosApp/tests/$test.m" "$@" -o "$work/$test"
        "$work/$test"
    done
fi
src=android-sample/src/main/kotlin/bes/max/mir/sample
for test in backend_mode dual dual_stop; do
    input=DualController
    if [ "$test" = backend_mode ]; then input=BackendSurfaceController; fi
    "$kotlin/bin/kotlinc" "$src/$input.kt" "verification/android_${test}_test.kt" -d "$work/$test.jar"
    "$JAVA_HOME/bin/java" -cp "$work/$test.jar:$kotlin/lib/kotlin-stdlib.jar" "bes.max.mir.sample.Android_${test}_testKt"
done
