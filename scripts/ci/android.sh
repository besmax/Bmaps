#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -euo pipefail

collect_diagnostics() {
    mkdir -p build/ci
    adb logcat -d -t 1500 > build/ci/logcat.txt || true
    adb exec-out screencap -p > build/ci/emulator.png || true
}

trap collect_diagnostics ERR
./gradlew :androidApp:connectedDebugAndroidTest \
    :core:storage:connectedAndroidDeviceTest \
    :domain:activity:connectedAndroidDeviceTest \
    :domain:map-builder:connectedAndroidDeviceTest \
    -Pandroid.injected.build.abi=x86_64 --max-workers=2 --continue --stacktrace --console=plain
