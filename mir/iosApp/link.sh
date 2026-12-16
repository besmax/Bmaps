#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/.."
sdk=${1:-iphonesimulator}
floor=$(awk -F '"' '/^ios-minVersion =/ {print $2}' gradle/libs.versions.toml)
case "$sdk" in
    iphonesimulator) target=iosSimulatorArm64; suffix=-simulator ;;
    iphoneos) target=iosArm64; suffix= ;;
    *) exit 2 ;;
esac
framework="mir-sample/build/bin/$target/debugFramework"
app="build/$target/MirProbe.app"
if [ "${2:-}" = transitions ]; then
    test "$sdk" = iphonesimulator
    app="build/$target/TransitionBoard.app"
    board="build/$target/transition_board.o"
    xcrun --sdk "$sdk" clang++ -std=c++20 -target "arm64-apple-ios$floor$suffix" \
        -Inative/include -I"mir-core/build/native/$target/cmake" -Dmir_raster_sample=mir_transition_board \
        -c verification/transition_board.cpp -o "$board"
    set -- -Dmir_raster_sample=mir_transition_board "$board"
else
    set --
fi
mkdir -p "$app"
cp -R iosApp/en.lproj "$app/"
cp -R sample-assets/third-party "$app/"
xcrun --sdk "$sdk" clang -target "arm64-apple-ios$floor$suffix" -fobjc-arc -fmodules "$@" \
    -F "$framework" -framework MirProbe -framework UIKit -framework Foundation \
    -framework Metal -framework QuartzCore -ObjC -lc++ -lsqlite3 -lz \
    -DMIR_BGFX=1 -DMIR_M24=1 -DMIR_M25=1 -DMIR_M26=1 -DMIR_M27=1 iosApp/MetalMotionRun.m iosApp/MetalMotionView.m -framework CoreGraphics iosApp/MetalDualSceneRun.m iosApp/MetalDualSceneView.m iosApp/MetalSceneRun.m iosApp/MetalSceneView.m -Inative/include iosApp/MetalProbeRun.m iosApp/MetalProbeView.m \
    -L "mir-core/build/native/$target/archive" -lmir_core -lbgfx -lbimg -lbx -lmir_bgfx_shaders \
    iosApp/main.m -o "$app/MirProbe"
cat > "$app/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleExecutable</key><string>MirProbe</string>
<key>CFBundleIdentifier</key><string>bes.max.mir.sample</string>
<key>CFBundleName</key><string>MirProbe</string>
<key>CFBundleVersion</key><string>1</string>
<key>CFBundleShortVersionString</key><string>1.0</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>MinimumOSVersion</key><string>$floor</string>
<key>CADisableMinimumFrameDurationOnPhone</key><true/>
<key>UILaunchScreen</key><dict/>
</dict></plist>
PLIST
if [ "$sdk" = iphonesimulator ]; then
    codesign --force --sign - "$app"
fi
