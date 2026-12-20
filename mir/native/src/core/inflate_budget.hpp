/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstddef>
#include <cstdlib>
#include <zlib.h>

namespace mir {
inline constexpr std::size_t inflateWorkspaceBytes = 64 * 1024;

struct InflateBudget {
    std::size_t remaining{inflateWorkspaceBytes};
    bool exceeded{};
};

inline voidpf allocateInflate(voidpf opaque, uInt count, uInt size) {
    auto& budget = *static_cast<InflateBudget*>(opaque);
    if (size && count > budget.remaining / size) {
        budget.exceeded = true;
        return nullptr;
    }
    budget.remaining -= std::size_t{count} * size;
    return std::calloc(count, size);
}

inline void freeInflate(voidpf, voidpf address) {
    std::free(address);
}

}
