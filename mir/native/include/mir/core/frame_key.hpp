/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstdint>

namespace mir {

/// A surface generation and submission revision scoped to one renderer owner.
struct FrameKey {
    std::uint64_t generation{}, revision{};
    bool operator==(const FrameKey&) const = default;
};

} // namespace mir
