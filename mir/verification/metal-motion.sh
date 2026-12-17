#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/.."
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
k=mir-sample/src/iosMain/kotlin/bes/max/mir/sample
c=mir-sample/src/commonMain/kotlin/bes/max/mir/sample
compiler=${KOTLIN_HOME:-/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc}
"$compiler/bin/kotlinc" "$c/ProbeMotion.kt" mir-core/src/commonMain/kotlin/bes/max/mir/Camera.kt \
    "$k/MetalMotionReplay.kt" "$k/MetalMotionPlayback.kt" iosApp/tests/MetalMotion*Test.kt -d "$build/tests.jar"
for test in Playback Replay; do
    "$JAVA_HOME/bin/java" -cp "$build/tests.jar:$compiler/lib/kotlin-stdlib.jar" \
        "bes.max.mir.sample.MetalMotion${test}TestKt" > "$build/$test"
done
for unit in camera plane; do
    xcrun --sdk macosx clang++ -std=c++20 -Inative/include -c "native/src/camera/$unit.cpp" -o "$build/$unit.o"
done
compile() {
    xcrun --sdk macosx clang -fobjc-arc -Wall -Werror -Inative/include -DMIR_M24=1 -DMIR_M27=1 \
        "$@" -framework Foundation -framework QuartzCore -framework CoreGraphics -o "$build/test"
}
for test in Timing Run; do
    set -- -IiosApp/tests/host -Wextra "iosApp/tests/MetalMotion${test}Test.m" iosApp/MetalSceneRun.m \
        iosApp/MetalMotionRun.m "$build/camera.o" "$build/plane.o" -lc++
    if [ "$test" = Run ]; then
        compile "$@" -DMIR_M26=1
        "$build/test" safe
        "$build/test" < "$build/Replay"
        "$build/test" m27 Pan shared < "$build/Replay"
        "$build/test" m27 Pan unique < "$build/Replay"
        "$build/test" m27 Pan track < "$build/Replay"
        "$build/test" m27 Pan polygon < "$build/Replay"
        "$build/test" m27 Pan clips < "$build/Replay"
        "$build/test" m27 Pan raster < "$build/Replay"
        "$build/test" gpu < "$build/Replay"
        "$build/test" base < "$build/Replay"
        "$build/test" base gpu < "$build/Replay"
    else
        compile "$@"
        "$build/test"
    fi
done
compile -IiosApp/tests/motion -DMIR_BGFX=1 -DMIR_M26=1 iosApp/tests/MetalMotionViewTest.m iosApp/MetalMotionView.m
"$build/test" m27 Combined m26-safe
"$build/test" m27 Combined
