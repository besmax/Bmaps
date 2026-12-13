#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

set -euo pipefail

work=${1:?Expected a working directory containing large.tif}
sources=("$PWD"/core/tiff-native/build/libtiff/tiff-*)
[[ ${#sources[@]} == 1 && -f "${sources[0]}/CMakeLists.txt" ]]
for mode in debug sanitized; do
    out="$work/dem-$mode"
    flags=""
    if [[ "$mode" == sanitized ]]; then
        flags="-fsanitize=address,undefined -fno-omit-frame-pointer"
    fi
    cmake -S core/tiff-native/src/main/cpp -B "$out" \
        -DBMAPS_TIFF_SOURCE="${sources[0]}" \
        -DBMAPS_DEM_TESTS=ON -DCMAKE_BUILD_TYPE=Debug -DCMAKE_C_FLAGS="$flags"
    cmake --build "$out" --target dem_test --parallel 4
    ctest --test-dir "$out" --output-on-failure --no-tests=error
    "$out/dem_test" --large "$work/large.tif"
done
