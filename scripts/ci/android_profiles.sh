#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -euo pipefail

terrain=feature/viewer/src/mirLab/composeResources/files/terrain
mkdir -p "$terrain"
probe=$(mktemp -d "$terrain/profile.XXXXXXXX")
trap 'rm -f -- "$probe/probe.bin"; rmdir -- "$probe"' EXIT
printf 'Mir Lab profile check\n' > "$probe/probe.bin"
apk=androidApp/build/intermediates/apk/debug/androidApp-debug.apk
entry=assets/composeResources/bmaps.feature.viewer.generated.resources/files/terrain/${probe##*/}/probe.bin

for profile in lab normal lab; do
    enabled=false
    if [[ $profile == lab ]]; then enabled=true; fi
    ./gradlew -Pbmaps.mirMode=composite --console=plain --no-build-cache -Pmir.lab="$enabled" \
        -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false \
        :androidApp:assembleDebug
    python3 -B scripts/check_mir_lab_assets.py --expect "$profile" --require-ui "$apk"
    if [[ $profile == lab ]]; then
        unzip -p "$apk" "$entry" | cmp - "$probe/probe.bin"
    fi
done
