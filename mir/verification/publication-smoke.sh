#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu

scope=${1:-portable}
case "$scope" in
    portable) mobile=false ;;
    mobile) mobile=true ;;
    *)
        echo "Usage: GRADLE=/path/to/gradle sh $0 [portable|mobile]" >&2
        exit 2
        ;;
esac

mir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
scratch=$(mktemp -d "${TMPDIR:-/tmp}/mir-publication.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
trap 'exit 1' HUP INT TERM

consumer="$scratch/consumer"
repository="$scratch/repository"
mkdir -p "$consumer/gradle"
cp -R "$mir/verification/publication-consumer/." "$consumer/"
cp "$mir/gradle/libs.versions.toml" "$consumer/gradle/"

run_gradle() {
    "${GRADLE:-gradle}" --offline --no-build-cache --no-configuration-cache --console=plain \
        "-Pmir.mobile=$mobile" "-Pmir.publicationRepository=$repository" \
        -Pandroid.builder.sdkDownload=false "$@"
}

if [ "$mobile" = true ]; then
    # Never touch the user's Maven Local even if the guard regresses.
    if "${GRADLE:-gradle}" -p "$mir" --offline --no-configuration-cache -Pmir.mobile=true -Pmir.samples=true \
        "-Dmaven.repo.local=$scratch/negative" :mir-test-support:publishToMavenLocal > "$scratch/guard.log" 2>&1; then
        echo "Graphics builds must reject Maven Local publication" >&2
        exit 1
    fi
    grep -q "Publish Mir libraries with mir.samples disabled" "$scratch/guard.log" || {
        tail -20 "$scratch/guard.log"
        exit 1
    }
fi
run_gradle -p "$mir" -Pmir.samples=false publishAllPublicationsToMirLocalRepository

set -- verifyJvmPublication
if [ "$mobile" = true ]; then
    set -- "$@" :android:verifyAndroidPublication linkDebugExecutableIosArm64 linkDebugExecutableIosSimulatorArm64
fi
run_gradle -p "$consumer" "$@"

printf 'Mir publication smoke passed (%s)\n' "$scope"
