/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/camera/viewport.hpp>

namespace mir::detail {

constexpr bool hasPositiveExtent(Viewport viewport) noexcept {
    return viewport.widthPixels > 0 && viewport.heightPixels > 0;
}

} // namespace mir::detail
