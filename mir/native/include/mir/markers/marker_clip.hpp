/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/placed_symbol.hpp>

#include <algorithm>
#include <cmath>
#include <numeric>
#include <optional>

namespace mir {

enum class MarkerMask { Square, Rounded, Circle };
enum class MarkerAspect { Crop, Fit };

struct AtlasRegion {
    int x, y, width, height, atlasWidth, atlasHeight;

    [[nodiscard]] bool valid() const {
        return x >= 0 && y >= 0 && width > 0 && height > 0 &&
            atlasWidth >= width && atlasHeight >= height &&
            x <= atlasWidth - width && y <= atlasHeight - height;
    }
};

[[nodiscard]] inline double markerRadiusAt(double from, double to, double progress) {
    return std::lerp(from, to, std::clamp(progress, 0., 1.));
}

/// Shared sampling and hit geometry for a marker. Construction validates the marker-local
/// slot, mask, aspect treatment and texel region before computing UVs.
class MarkerClip {
public:
    SymbolBox maskBox, imageBox;
    double radius;

    [[nodiscard]] static std::optional<MarkerClip> make(SymbolBox slot, MarkerMask mask,
            double radius, MarkerAspect aspect, AtlasRegion atlas) {
        if (!slot.valid() || !atlas.valid() || !std::isfinite(radius)) return {};
        double width = slot.right - slot.left, height = slot.bottom - slot.top;
        if (!std::isfinite(width) || !std::isfinite(height)) return {};
        const double side = std::min(width, height);
        switch (mask) {
            case MarkerMask::Square: radius = 0; break;
            case MarkerMask::Rounded: radius = std::clamp(radius, 0., side / 2); break;
            case MarkerMask::Circle:
                slot = centered(slot, side, side);
                width = height = side;
                radius = side / 2;
                break;
            default: return {};
        }

        const double scaleX = width / atlas.width, scaleY = height / atlas.height;
        SymbolBox image = slot;
        double scale;
        switch (aspect) {
            case MarkerAspect::Crop: scale = std::max(scaleX, scaleY); break;
            case MarkerAspect::Fit:
                scale = std::min(scaleX, scaleY);
                image = centered(slot, scaleX <= scaleY ? width : scale * atlas.width,
                                      scaleY <= scaleX ? height : scale * atlas.height);
                break;
            default: return {};
        }
        if (!image.valid() || !(scale > 0)) return {};
        return MarkerClip(slot, image, radius, atlas, scale);
    }

    [[nodiscard]] AtlasRegion atlas() const { return atlas_; }
    [[nodiscard]] LocalPoint vertexUv(LocalPoint local) const {
        return {(atlas_.x + atlas_.width * .5 + (local.x - std::midpoint(imageBox.left, imageBox.right)) / scale_) / atlas_.atlasWidth,
                (atlas_.y + atlas_.height * .5 + (local.y - std::midpoint(imageBox.top, imageBox.bottom)) / scale_) / atlas_.atlasHeight};
    }

    /// UVs address a level-zero bilinear atlas. Clamp after mapping into source texels
    /// so the interior has the same sampling rate as a standalone image.
    [[nodiscard]] LocalPoint uv(LocalPoint local) const {
        const auto axis = [this](double value, double low, double high, int start, int count, int extent) {
            double texel = (value - std::midpoint(low, high)) / scale_ + count * .5;
            return (start + std::clamp(texel, .5, count - .5)) / extent;
        };
        return {axis(local.x, imageBox.left, imageBox.right, atlas_.x, atlas_.width, atlas_.atlasWidth),
                axis(local.y, imageBox.top, imageBox.bottom, atlas_.y, atlas_.height, atlas_.atlasHeight)};
    }

    [[nodiscard]] bool contains(LocalPoint local) const {
        return local.x >= imageBox.left && local.x < imageBox.right &&
               local.y >= imageBox.top && local.y < imageBox.bottom && insideCorners(local);
    }

    [[nodiscard]] bool hit(const PlacedSymbol& placed, LocalPoint screen) const {
        auto image = placed;
        image.box = imageBox;
        if (!image.contains(screen)) return false;
        const double dx = screen.x - image.anchor.x, dy = screen.y - image.anchor.y;
        return insideCorners({(dx * image.cosine + dy * image.sine) / image.symbol.pose.scale,
                              (dy * image.cosine - dx * image.sine) / image.symbol.pose.scale});
    }

private:
    AtlasRegion atlas_;
    double scale_;

    MarkerClip(SymbolBox mask, SymbolBox image, double r, AtlasRegion atlas, double scale)
        : maskBox(mask), imageBox(image), radius(r), atlas_(atlas), scale_(scale) {}

    static SymbolBox centered(SymbolBox box, double width, double height) {
        if (width < box.right - box.left) {
            const double center = std::midpoint(box.left, box.right);
            box.left = center - width / 2;
            box.right = center + width / 2;
        }
        if (height < box.bottom - box.top) {
            const double center = std::midpoint(box.top, box.bottom);
            box.top = center - height / 2;
            box.bottom = center + height / 2;
        }
        return box;
    }

    [[nodiscard]] bool insideCorners(LocalPoint p) const {
        if (radius == 0) return true;
        const double dx = std::max({maskBox.left + radius - p.x, p.x - (maskBox.right - radius), 0.});
        const double dy = std::max({maskBox.top + radius - p.y, p.y - (maskBox.bottom - radius), 0.});
        return std::hypot(dx, dy) <= radius;
    }
};

} // namespace mir
