/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstdint>
#include <span>

namespace mir {

/// Inputs are equally sized, tightly packed straight RGBA8 images. Both operations
/// use encoded sRGB components and linear alpha, and write premultiplied RGBA8
/// rounded to nearest (ties up). Output may exactly alias an input. Invalid byte
/// counts, partial overlap or values outside [0, 1] fail without writing.
[[nodiscard]] bool mixRasterRgba8(std::span<const std::uint8_t> oldPixels,
                                  std::span<const std::uint8_t> newPixels,
                                  double replacement,
                                  std::span<std::uint8_t> output) noexcept;

/// Borrowed old and new straight-alpha RGBA8 spans for one source-over layer.
struct RasterLayer {
    std::span<const std::uint8_t> oldPixels;
    std::span<const std::uint8_t> newPixels;
    double replacement{}; // 0 selects old, 1 selects new. Repeat the span for static imagery.
    double opacity{1};
    bool visible{true};
};

/// Bottom to top over transparent black. Apply opacity to the mixed pixel once.
/// Keep full precision until the final store. The upload helper above instead
/// stops before opacity, for ONE / ONE_MINUS_SRC_ALPHA blending in encoded space.
[[nodiscard]] bool compositeRasterRgba8(std::span<const RasterLayer> layers,
                                        std::span<std::uint8_t> output) noexcept;

} // namespace mir
