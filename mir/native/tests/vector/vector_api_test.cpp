/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include <cassert>
#include <algorithm>
#include <array>

int main() {
    const uint8_t bytes[]{26,19,120,2,10,1,'r',40,16,18,10,24,2,34,6,9,0,16,10,32,0};
    const int8_t layers[]{119,97,116,101,114,0,114,0};
    const double widths[]{-1,4};
    std::array<float, 90> out{};
    auto read = [&](size_t n, size_t capacity) {
        return mir_vector_mesh(bytes, n, layers, sizeof layers, widths, 2, 256, out.data(), capacity);
    };
    assert(read(sizeof bytes, 10) == 2);
    for (int i : {0, 9}) {
        assert(out[i] == 1 && out[i+1] == 1 && out[i+2] == 1);
        for (int p : {3,5,7}) {
            assert(out[i+p] == 0 || out[i+p] == 256);
            assert(out[i+p+1] == 126 || out[i+p+1] == 130);
        }
    }
    out.fill(42);
    assert(read(sizeof bytes, 1) == MIR_VECTOR_LIMIT);
    assert(read(sizeof bytes-1, 10) == MIR_VECTOR_INVALID);
    assert(read(0, 10) == 0);
    assert(mir_vector_mesh(bytes, sizeof bytes, layers, sizeof layers-1, widths, 2, 256, out.data(), 10) == MIR_VECTOR_INVALID);
    assert(std::all_of(out.begin(),out.end(),[](float f){return f==42;}));
}
