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
compile() {
    name=$1
    shift
    xcrun --sdk macosx clang -fobjc-arc -Wall -Wextra -Werror -IiosApp/tests/host \
        -Inative/include -framework Foundation -framework QuartzCore -framework CoreGraphics \
        -DMIR_M24=1 -DMIR_M26=1 iosApp/MetalSceneRun.m "$@" -o "$build/$name"
    "$build/$name"
}
compile closed -DBEFORE_PREPARE_ONLY iosApp/tests/MetalRecoveryTest.m
compile single iosApp/tests/MetalRecoveryTest.m
for op in a s f x; do "$build/single" "$op"; done
compile dual -DMIR_M25=1 iosApp/MetalDualSceneRun.m iosApp/tests/MetalRecoveryTest.m
"$build/dual" d
"$build/dual" r
compile fallback -DMIR_M25=1 iosApp/MetalDualSceneRun.m iosApp/tests/MetalFallbackTest.m
"$build/fallback" safe
"$build/fallback" stop
