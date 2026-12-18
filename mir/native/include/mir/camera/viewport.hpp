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

class Graphics;

/// Drawable width and height in physical pixels.
struct Viewport {
    std::uint32_t widthPixels;
    std::uint32_t heightPixels;
};

/// Returns false for a zero dimension and leaves graphics untouched.
[[nodiscard]] bool applyViewport(Graphics& graphics, Viewport viewport) noexcept;

} // namespace mir
