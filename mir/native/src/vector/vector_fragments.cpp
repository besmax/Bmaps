/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector_fragments.hpp"

#include <numbers>

namespace mir::mvt {
namespace {
bool valid(const TileFragment& fragment) {
    const auto extent = fallback::extent({fragment.key, fragment.clip});
    return extent && !fallback::empty(fragment.clip) && *extent == fragment.clip;
}
}

std::optional<SymbolBox> sourceClip(const TileFragment& fragment, double sourcePixels) {
    if (!valid(fragment) || !(sourcePixels > 0) || !std::isfinite(sourcePixels)) return {};
    const auto& key = fragment.key;
    const auto side = 1LL << (52 - key.level);
    const auto x = key.x * side, y = key.y * side;
    const auto& r = fragment.clip;
    const auto scale = sourcePixels / side;
    SymbolBox box{(r.left-x)*scale, (r.top-y)*scale, (r.right-x)*scale, (r.bottom-y)*scale};
    if (!box.valid()) return {};
    return box;
}

std::optional<std::array<LocalPoint, 4>> projectFragment(
    const TileFragment& fragment, int cameraLevel, PlaneTransform view, double degrees) {
    if (!valid(fragment) || cameraLevel < 0 || cameraLevel > 52 || !std::isfinite(degrees)) return {};
    const auto side = 1LL << (52 - cameraLevel);
    auto axis = [side](std::int64_t index) {
        return PlaneAxis{index / side, double(index % side) / side};
    };
    const auto& clip = fragment.clip;
    const auto left = axis(clip.left), right = axis(clip.right);
    const auto top = axis(clip.top), bottom = axis(clip.bottom);
    const PlanePoint corners[]{{left, top}, {right, top}, {right, bottom}, {left, bottom}};
    const auto radians = std::remainder(degrees, 360.) * std::numbers::pi / 180;
    const double c = std::cos(radians), s = std::sin(radians);
    std::array<LocalPoint, 4> quad;
    for (std::size_t i = 0; i < quad.size(); ++i) {
        const auto p = view.project(corners[i]);
        if (!p) return {};
        quad[i] = {p->x*c - p->y*s, p->x*s + p->y*c};
        if (!std::isfinite(quad[i].x) || !std::isfinite(quad[i].y)) return {};
    }
    return quad;
}

bool ownsAnchor(const TileFragment& fragment, std::int64_t x52, std::int64_t y52) {
    const auto& r = fragment.clip;
    return valid(fragment) && r.left <= x52 && x52 < r.right && r.top <= y52 && y52 < r.bottom;
}
}
