/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/raster.hpp>

#include <array>
#include <cmath>
#include <cstddef>
#include <functional>

namespace mir {
namespace {

using Bytes = std::span<const std::uint8_t>;
using Pixel = std::array<double, 4>;

bool compatible(Bytes input, Bytes output) noexcept {
    if (input.size() != output.size()) return false;
    if (input.empty() || input.data() == output.data()) return true;
    const std::less_equal<const std::uint8_t*> beforeOrAt;
    return beforeOrAt(input.data() + input.size(), output.data()) ||
           beforeOrAt(output.data() + output.size(), input.data());
}

bool valid(const RasterLayer& layer, Bytes output) noexcept {
    return layer.replacement >= 0 && layer.replacement <= 1 &&
           layer.opacity >= 0 && layer.opacity <= 1 &&
           compatible(layer.oldPixels, output) && compatible(layer.newPixels, output);
}

Pixel mix(const RasterLayer& layer, std::size_t offset) noexcept {
    const auto* oldPixel = layer.oldPixels.data() + offset;
    const auto* newPixel = layer.newPixels.data() + offset;
    const double oldAlpha = oldPixel[3];
    const double newAlpha = newPixel[3];
    Pixel pixel;
    for (std::size_t c = 0; c < 3; ++c) {
        pixel[c] = std::lerp(oldPixel[c] * oldAlpha, newPixel[c] * newAlpha, layer.replacement) / 255;
    }
    pixel[3] = std::lerp(oldAlpha, newAlpha, layer.replacement);
    return pixel;
}

void store(const Pixel& pixel, std::uint8_t* output) noexcept {
    for (std::size_t c = 0; c < pixel.size(); ++c) {
        output[c] = static_cast<std::uint8_t>(std::lround(pixel[c]));
    }
}

} // namespace

bool mixRasterRgba8(Bytes oldPixels, Bytes newPixels, double replacement,
                    std::span<std::uint8_t> output) noexcept {
    const RasterLayer layer{oldPixels, newPixels, replacement};
    if (output.size() % 4 || !valid(layer, output)) return false;
    for (std::size_t i = 0; i < output.size(); i += 4) {
        store(mix(layer, i), output.data() + i);
    }
    return true;
}

bool compositeRasterRgba8(std::span<const RasterLayer> layers,
                          std::span<std::uint8_t> output) noexcept {
    if (output.size() % 4) return false;
    for (const auto& layer : layers) {
        if (!valid(layer, output)) return false;
    }
    for (std::size_t i = 0; i < output.size(); i += 4) {
        Pixel result{};
        for (const auto& layer : layers) {
            if (!layer.visible || layer.opacity == 0) continue;
            const Pixel source = mix(layer, i);
            const double remaining = 1 - source[3] * layer.opacity / 255;
            for (std::size_t c = 0; c < result.size(); ++c) {
                result[c] = source[c] * layer.opacity + result[c] * remaining;
            }
        }
        store(result, output.data() + i);
    }
    return true;
}

} // namespace mir
