/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_clip.hpp>

#include <algorithm>
#include <array>
#include <bit>
#include <cmath>
#include <cstdint>
#include <limits>
#include <span>
#include <unordered_map>
#include <utility>

namespace mir {

/// Top-down, tightly packed premultiplied RGBA8 pixels in encoded sRGB.
/// scratchBytes bounds coverage mask storage in 16 by 16 pixel blocks.
struct TrackTarget {
    std::uint32_t width, height;
    std::span<std::uint8_t> pixels;
    std::size_t scratchBytes = 16 * 1024 * 1024;
};

namespace track_detail {

struct TrackIds {
    std::span<std::uint32_t> pixels{};
    std::uint32_t id{};
};

inline bool composite(std::uint8_t* pixel, std::uint32_t argb, int samples) {
    const auto alpha = ((argb >> 24) * samples + 32) / 64;
    if (!alpha) return false;
    const auto channel = [alpha](unsigned src, unsigned dst) {
        return (src * alpha + dst * (255 - alpha) + 127) / 255;
    };
    pixel[0] = channel((argb >> 16) & 255, pixel[0]);
    pixel[1] = channel((argb >> 8) & 255, pixel[1]);
    pixel[2] = channel(argb & 255, pixel[2]);
    pixel[3] = channel(255, pixel[3]);
    return true;
}

// Each subscanline intersects the convex hull of two endpoint disks in one span.
struct Capsule {
    LocalPoint a, b;
    double radius;
    LocalPoint normal;

    static Capsule make(LocalPoint a, LocalPoint b, double radius) {
        const auto d = subtract(b, a);
        const auto length = std::hypot(d.x, d.y);
        return {a, b, radius, length ? scale({-d.y, d.x}, radius / length) : LocalPoint{}};
    }

    std::pair<double, double> spanAt(double y) const {
        double left = std::numeric_limits<double>::infinity(), right = -left;
        for (auto center : {a, b}) {
            const double dy = y - center.y;
            if (std::abs(dy) > radius) continue;
            const auto dx = std::sqrt(std::max(0., radius * radius - dy * dy));
            left = std::min(left, center.x - dx);
            right = std::max(right, center.x + dx);
        }
        if (b.y != a.y) {
            for (auto side : {normal, scale(normal, -1)}) {
                const auto t = (y - (a.y + side.y)) / (b.y - a.y);
                if (t < 0 || t > 1) continue;
                const auto x = std::lerp(a.x, b.x, t) + side.x;
                left = std::min(left, x);
                right = std::max(right, x);
            }
        }
        return {left, right};
    }
};

struct SolidBrush {
    struct Pixel {
        std::uint64_t mask{};
    };
    std::uint32_t argb;

    bool shade(Pixel&, const ClippedEdge&, LocalPoint) const { return (argb >> 24) != 0; }
    std::uint32_t color(const Pixel&) const { return argb; }
};

template<class Brush>
class Coverage {
    static constexpr unsigned side = 16;
    using Block = std::array<typename Brush::Pixel, side * side>;

public:
    Coverage(TrackTarget target, Brush brush) : target_(target), brush_(brush) {}

    std::uint64_t bandHeight() const {
        const auto blocksWide = (std::uint64_t(target_.width) + side - 1) / side;
        return target_.scratchBytes / sizeof(Block) / blocksWide * side;
    }

    void reset(std::uint64_t start, std::uint64_t height) {
        blocks_.clear();
        overflow = false;
        firstRow_ = start * 8;
        lastRow_ = (start + height) * 8;
    }

    void addEdge(const ClippedEdge& edge, double radius) {
        if (overflow) return;
        const auto shape = Capsule::make(edge.from.pixel, edge.to.pixel, radius);
        const auto start = std::max(firstRow_, sample(std::min(shape.a.y, shape.b.y) - radius, target_.height));
        const auto end = std::min(lastRow_, sample(std::max(shape.a.y, shape.b.y) + radius, target_.height));
        for (auto y = start; y < end; ++y) {
            const auto [low, high] = shape.spanAt((y + .5) / 8);
            const auto first = sample(low, target_.width), last = sample(high, target_.width);
            if (first < last && !mark(first, last, y, edge)) {
                overflow = true;
                return;
            }
        }
    }

    bool blend(TrackIds ids) const {
        if (overflow) return false;
        for (const auto& [key, block] : blocks_) {
            const auto base = (key / target_.width) * side * target_.width + (key % target_.width) * side;
            for (unsigned i = 0; i < block.size(); ++i) {
                if (!block[i].mask) continue;
                const auto index = base + (i / side) * std::size_t(target_.width) + i % side;
                const bool drawn = composite(target_.pixels.data() + 4 * index,
                                             brush_.color(block[i]), std::popcount(block[i].mask));
                if (drawn && !ids.pixels.empty()) ids.pixels[index] = ids.id;
            }
        }
        return true;
    }

private:
    static std::uint64_t sample(double x, unsigned limit) {
        return static_cast<std::uint64_t>(std::clamp(std::ceil(x * 8 - .5), 0., 8. * limit));
    }

    bool mark(std::uint64_t first, std::uint64_t last, std::uint64_t row, const ClippedEdge& edge) {
        const auto y = row / 8;
        for (auto x = first / 8; x <= (last - 1) / 8;) {
            const auto key = (y / side) * target_.width + x / side;
            if (blocks_.size() >= target_.scratchBytes / sizeof(Block) && !blocks_.contains(key)) return false;
            auto& block = blocks_[key];
            const auto end = std::min((last + 7) / 8, (x / side + 1) * side);
            for (; x < end; ++x) {
                const auto lo = std::max(first, x * 8) - x * 8;
                const auto hi = std::min(last, x * 8 + 8) - x * 8;
                const auto bits = (1ULL << hi) - (1ULL << lo);
                auto& pixel = block[(y % side) * side + x % side];
                if (!brush_.shade(pixel, edge, {x + .5, y + .5})) continue;
                pixel.mask |= bits << ((row % 8) * 8);
            }
        }
        return true;
    }

    TrackTarget target_;
    Brush brush_;
    std::unordered_map<std::uint64_t, Block> blocks_;
    std::uint64_t firstRow_{}, lastRow_ = std::uint64_t(target_.height) * 8;
    bool overflow{};
};

template<class Brush, class Visit>
bool rasterEdges(double width, Brush brush, TrackTarget target, TrackIds ids, Visit visit) {
    if (!(width > 0) || !std::isfinite(width) || !target.width || !target.height ||
        std::uint64_t(target.width) * target.height > target.pixels.size() / 4) return false;
    if (!ids.pixels.empty() && ids.pixels.size() != std::uint64_t(target.width) * target.height) return false;
    Coverage coverage(target, brush);
    const auto draw = [&](const ClippedEdge& edge) { coverage.addEdge(edge, width / 2); };
    if (!visit(draw)) return false;
    if (coverage.blend(ids)) return true;

    // Projection has succeeded for the full immutable path. Each subsequent band
    // fits even if every block is touched, so it can commit independently.
    const auto height = coverage.bandHeight();
    if (!height) return false;
    for (std::uint64_t y = 0; y < target.height; y += height) {
        coverage.reset(y, height);
        if (!visit(draw) || !coverage.blend(ids)) return false;
    }
    return true;
}

template<class Brush>
bool raster(const MeasuredTrack& path, mir_camera_snapshot camera, double width,
            Brush brush, TrackTarget target, TrackIds ids = {}) {
    const LocalPoint viewport{double(target.width), double(target.height)};
    return rasterEdges(width, brush, target, ids, [&](auto draw) {
        return clipTrack(path, camera, viewport, width / 2, draw).has_value();
    });
}

} // namespace track_detail

/// CPU reference stroke with round joins and caps. Width is in physical pixels and color
/// is straight ARGB8. Unions 8x8 sample masks before source-over so each pixel blends once
/// per call. Invalid inputs, projection errors and exhausted mask budgets leave pixels intact.
[[nodiscard]] inline bool rasterTrack(const MeasuredTrack& path, mir_camera_snapshot camera,
        double width, std::uint32_t argb, TrackTarget target) {
    return track_detail::raster(path, camera, width, track_detail::SolidBrush{argb}, target);
}

} // namespace mir
