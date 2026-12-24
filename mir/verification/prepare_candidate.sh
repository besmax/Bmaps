#!/bin/bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -euo pipefail

root=$(git rev-parse --show-toplevel)
cd "$root"
test -z "$(git status --porcelain -- mir gradlew gradle/wrapper scripts/check_mir_dokka.gradle)" || { echo 'Commit Mir changes first' >&2; exit 1; }
revision=$(git rev-parse HEAD)
out=${1:?Pass a new absolute scratch directory}
mode=${2:---rehearsal}
[[ $# -le 2 && ( "$mode" == --unsigned || "$mode" == --rehearsal ) ]] || exit 2
case "$out" in /*) ;; *) exit 2 ;; esac
mkdir "$out"
echo "Producer revision $revision"
git archive "$revision" gradlew gradle/wrapper mir scripts/check_mir_dokka.gradle | tar -xf - -C "$out"
mkdir -p "$out/mir/build/deps"
cp "${MIR_DEPS_DIR:-$root/mir/build/deps}"/*.tar.gz "$out/mir/build/deps/"
unset MIR_DEPS_DIR
python3 -B "$out/mir/verification/prepare_bgfx.py"
cd "$out"
export MIR_REPRODUCIBLE_ROOT="$(pwd -P)"
export SOURCE_DATE_EPOCH="$(git -C "$root" show -s --format=%ct "$revision")"
export ZERO_AR_DATE=1
./gradlew -p mir --offline --no-build-cache --no-configuration-cache --max-workers=2 \
    -Pkotlin.compiler.execution.strategy=in-process -Pmir.dokka=true -Pmir.checkAbi=true \
    -Pmir.candidate=true -Pmir.publicationRepository="$out/raw" -I "$out/scripts/check_mir_dokka.gradle" \
    checkKotlinAbi :verifyMirDokka publishAllPublicationsToMirLocalRepository
python3 -B mir/verification/candidate.py "$out/repo" --stage-from "$out/raw"
python3 -B mir/verification/android_abi.py "$out/repo"
if [[ "$mode" == --unsigned ]]; then
    python3 -B mir/verification/central_bundle.py "$out/repo" "$revision" pin
    exit 0
fi
python3 -B mir/verification/rehearsal.py "$out/deployment" prepare "$out/repo" "$revision"
