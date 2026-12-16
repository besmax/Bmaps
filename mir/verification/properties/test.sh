#!/bin/sh
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
kotlin_home=${KOTLIN_HOME:-/Applications/Android Studio.app/Contents/plugins/Kotlin/kotlinc}
motion=../../mir-sample/src/commonMain/kotlin/bes/max/mir/sample/MarkerMotion.kt

# target marker time duration scale opacity, or frame time (both markers).
cat > "$out/events" <<'EVENTS'
target 0 0 4 3 1
target 1 0 4 1 0
frame 0
frame 1
target 0 2 4 1 1
target 1 2 4 2 0
frame 2
frame 3
frame 4
frame 6
frame 7
EVENTS

# time marker scale opacity
cat > "$out/poses" <<'POSES'
0 0 1.000000 0.000000
0 1 2.000000 1.000000
1 0 1.312500 0.156250
1 1 1.843750 0.843750
2 0 2.000000 0.500000
2 1 1.500000 0.500000
3 0 1.843750 0.578125
3 1 1.578125 0.421875
4 0 1.500000 0.750000
4 1 1.750000 0.250000
6 0 1.000000 1.000000
6 1 2.000000 0.000000
7 0 1.000000 1.000000
7 1 2.000000 0.000000
POSES
cp "$out/poses" "$out/native.expected"
cp "$out/poses" "$out/kotlin.expected"
echo 'native transition commands 4' >> "$out/native.expected"
echo 'kotlin property updates 14' >> "$out/kotlin.expected"

c++ -std=c++17 -Wall -Wextra -Werror replay.cpp -o "$out/native"
compiler=${KOTLINC:-kotlinc}
if ! command -v "$compiler" >/dev/null 2>&1; then compiler="$kotlin_home/bin/kotlinc"; fi
"$compiler" "$motion" Replay.kt -include-runtime -d "$out/checks.jar"
"$out/native" < "$out/events" > "$out/native.actual"
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$out/checks.jar" < "$out/events" > "$out/kotlin.actual"

status=0
for path in native kotlin; do
    diff -u "$out/$path.expected" "$out/$path.actual" || status=1
    tail -1 "$out/$path.actual"
done
exit "$status"
