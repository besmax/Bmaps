#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")/../.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
kotlin_home=${KOTLIN_HOME:-/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc}
compiler=${KOTLINC:-kotlinc}
if ! command -v "$compiler" >/dev/null 2>&1; then compiler="$kotlin_home/bin/kotlinc"; fi
"$compiler" mir-sample/src/commonMain/kotlin/bes/max/mir/sample/PhotoStack.kt \
    verification/dense/DenseScene.kt -include-runtime -d "$out/dense.jar"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Xms256m -Xmx256m -jar "$out/dense.jar" "$@"
