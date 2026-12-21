/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/geometry/track.h>

#include <array>
#include <cassert>

int main() {
    constexpr double xy[]{-8, 0, 8, 0};
    constexpr int32_t runs[]{0};
    constexpr double stops[]{0, -65536, 16, -16776961};
    constexpr double values[]{0, 16};
    std::array<uint8_t, 9 * 9 * 4> pixels{};
    const auto blank = pixels;
    assert(mir_track_render(xy, 4, runs, 1, values, 2, stops, 4, 0, 1, 0, 1, 9, 9,
                            pixels.data(), pixels.size()) == MIR_OK);
    assert(pixels[160] == 128 && pixels[162] == 128 && pixels[163] == 255);
    pixels = blank;
    for (auto size : {0, 1, 3, 5}) {
        assert(mir_track_render(xy, size, runs, 1, values, 2, stops, 4, 0, 1, 0, 1, 9, 9,
                                pixels.data(), pixels.size()) == MIR_INVALID_ARGUMENT);
    }
    assert(mir_track_render(xy, 4, runs, 1, nullptr, 2, stops, 4, 0, 1, 0, 1, 9, 9,
                            pixels.data(), pixels.size()) == MIR_INVALID_ARGUMENT);
    assert(mir_track_render(xy, 4, runs, 1, values, 2, stops, 4, 0, 1, 0, 1, 9, 9,
                            pixels.data(), 320) == MIR_INVALID_ARGUMENT);
    assert(pixels == blank);
}
