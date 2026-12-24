#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -euo pipefail

root=$(git rev-parse --show-toplevel)
cd "$root"
echo "Checking committed sources from $(git rev-parse HEAD)"
work=$(mktemp -d "${TMPDIR:-/tmp}/mir-distribution.XXXXXXXX")
trap 'rm -r -- "$work"' EXIT
mkdir "$work/host" "$work/consumer"
git archive HEAD mir | tar -xf - -C "$work"
git archive HEAD -- . ':(exclude)mir' | tar -xf - -C "$work/host"
test ! -e "$work/host/mir"
mir="$work/mir"
repo="$work/repository"
mkdir -p "$mir/build/deps"
cp "${MIR_DEPS_DIR:-$root/mir/build/deps}"/*.tar.gz "$mir/build/deps/"
unset MIR_DEPS_DIR
cd "$work"
python3 -B "$mir/verification/prepare_bgfx.py"
(cd "$mir/verification" && python3 -B -m unittest test_shared_bgfx_link test_shared_bgfx_m21_link compare_vulkan_test test_android_abi test_android_exports)

gradle=("$work/host/gradlew" --no-daemon --no-configuration-cache --console=plain --max-workers=2
    -Pmir.mobile=true -Pmir.compose=true -Pmir.renderer=true -Pmir.samples=false
    -Pmir.direct=false -Pmir.driver=bgfx -Pmir.lab=false -Pkotlin.compiler.execution.strategy=in-process)
run_gradle() {
    local phase=$1 started=$SECONDS
    shift
    "${gradle[@]}" "$@"
    local elapsed=$((SECONDS - started))
    echo "Mir $phase completed in ${elapsed}s"
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
        echo "- Mir $phase took ${elapsed}s" >> "$GITHUB_STEP_SUMMARY"
    fi
}

run_gradle mir -p "$mir" -Pmir.checkAbi=true -Pmir.publicationRepository="$repo" \
    checkKotlinAbi publishAllPublicationsToMirLocalRepository
python3 -B "$mir/verification/publication_check.py" "$repo" mobile
python3 -B "$mir/verification/android_abi.py" "$repo"
cp -R "$mir/verification/publication-consumer/." "$work/consumer/"
mkdir -p "$work/consumer/gradle"
cp "$mir/gradle/libs.versions.toml" "$work/consumer/gradle/"
rm -r -- "$mir"
test ! -e "$mir"
run_gradle consumer -p "$work/consumer" -Pmir.publicationRepository="$repo" \
    verifyJvmPublication :android:verifyAndroidPublication \
    linkDebugExecutableIosArm64 linkDebugExecutableIosSimulatorArm64
rm -r -- "$work/consumer"
run_gradle host -p "$work/host" -Pbmaps.mirRepository="$repo" \
    -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false \
    :androidApp:assembleDebug :shared:compileKotlinIosSimulatorArm64 :shared:linkDebugFrameworkIosSimulatorArm64

# Xcode invokes a separate Gradle process in this disposable host export.
cd "$work/host"
unset BMAPS_MIR_LAB
cat >> gradle.properties <<'EOF'

bmaps.mirMode=published
org.gradle.workers.max=2
org.gradle.daemon=false
mir.lab=false
mir.driver=bgfx
mir.direct=false
EOF
run_gradle published -I scripts/check_mir_resolution.gradle :androidApp:clean verifyMirResolution \
    -Pandroid.injected.build.abi=arm64-v8a :androidApp:assembleDebug
shopt -s nullglob
apks=(androidApp/build/{intermediates,outputs}/apk/debug/*.apk)
shopt -u nullglob
if [[ ${#apks[@]} != 1 ]]; then
    echo "Expected one fresh debug APK, found ${#apks[@]}" >&2
    exit 1
fi
aar=$(cat build/mirVerification/android.path)
python3 -B scripts/mir_app_notices.py verify "$aar" "${apks[0]}"
unzip -p "$aar" jni/arm64-v8a/libmir.so > "$work/mir.so"
unzip -p "${apks[0]}" lib/arm64-v8a/libmir.so | cmp - "$work/mir.so"
xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug \
    -destination 'generic/platform=iOS Simulator' -derivedDataPath "$work/Derived" \
    ARCHS=arm64 CODE_SIGNING_ALLOWED=NO build
python3 -B scripts/mir_app_notices.py verify "$(cat build/mirVerification/simulator.path)" \
    "$work/Derived/Build/Products/Debug-iphonesimulator/Bmaps.app"

# A warm Central cache must not mask a missing variant in an explicit local candidate.
mkdir "$work/empty"
if "${gradle[@]}" -Pbmaps.mirMode=local -Pbmaps.mirRepository="$work/empty" \
    -Pbmaps.mirCandidate=true :shared:stageMirNoticesIosArm64 > "$work/missing.log" 2>&1; then
    echo "Missing Mir unexpectedly resolved" >&2
    exit 1
fi
grep -F 'Could not find io.github.besmax.mir:mir-core-iosarm64:' "$work/missing.log" || { cat "$work/missing.log"; exit 1; }
