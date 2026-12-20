/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/geometry/track_clip.hpp>

#include <bit>
#include <span>
#include <unordered_map>

namespace mir {

/// Top-down, tightly packed premultiplied RGBA8 pixels in encoded sRGB.
/// scratchBytes bounds coverage mask storage in 16 by 16 pixel blocks.
struct TrackTarget {
    std::uint32_t width, height;
    std::span<std::uint8_t> pixels;
    std::size_t scratchBytes = 16 * 1024 * 1024;
};

namespace track_detail {

inline void composite(std::uint8_t* pixel, std::uint32_t argb, int samples) {
    const auto alpha = ((argb >> 24) * samples + 32) / 64;
    const auto channel = [alpha](unsigned src, unsigned dst) {
        return (src * alpha + dst * (255 - alpha) + 127) / 255;
    };
    pixel[0] = channel((argb >> 16) & 255, pixel[0]);
    pixel[1] = channel((argb >> 8) & 255, pixel[1]);
    pixel[2] = channel(argb & 255, pixel[2]);
    pixel[3] = channel(255, pixel[3]);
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

class Coverage {
    static constexpr unsigned side = 16;
    using Block = std::array<std::uint64_t, side * side>;

public:
    explicit Coverage(TrackTarget target) : target_(target) {}

    void addEdge(const ClippedEdge& edge, double radius) {
        if (overflow) return;
        const auto shape = Capsule::make(edge.from.pixel, edge.to.pixel, radius);
        const auto start = sample(std::min(shape.a.y, shape.b.y) - radius, target_.height);
        const auto end = sample(std::max(shape.a.y, shape.b.y) + radius, target_.height);
        for (auto y = start; y < end; ++y) {
            const auto [low, high] = shape.spanAt((y + .5) / 8);
            const auto first = sample(low, target_.width), last = sample(high, target_.width);
            if (first < last && !mark(first, last, y)) {
                overflow = true;
                return;
            }
        }
    }

    bool blend(std::uint32_t argb) const {
        if (overflow) return false;
        for (const auto& [key, block] : blocks_) {
            const auto base = (key / target_.width) * side * target_.width + (key % target_.width) * side;
            for (unsigned i = 0; i < block.size(); ++i) {
                if (!block[i]) continue;
                const auto index = base + (i / side) * std::size_t(target_.width) + i % side;
                composite(target_.pixels.data() + 4 * index, argb, std::popcount(block[i]));
            }
        }
        return true;
    }

private:
    static std::uint64_t sample(double x, unsigned limit) {
        return static_cast<std::uint64_t>(std::clamp(std::ceil(x * 8 - .5), 0., 8. * limit));
    }

    bool mark(std::uint64_t first, std::uint64_t last, std::uint64_t row) {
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
                block[(y % side) * side + x % side] |= bits << ((row % 8) * 8);
            }
        }
        return true;
    }

    TrackTarget target_;
    std::unordered_map<std::uint64_t, Block> blocks_;
    bool overflow{};
};

} // namespace track_detail

/// CPU reference stroke with round joins and caps. Width is in physical pixels and color
/// is straight ARGB8. Unions 8x8 sample masks before source-over so each pixel blends once
/// per call. Invalid inputs, projection errors and exhausted mask budgets leave pixels intact.
[[nodiscard]] inline bool rasterTrack(const MeasuredTrack& path, mir_camera_snapshot camera,
        double width, std::uint32_t argb, TrackTarget target) {
    if (!(width > 0) || !target.width || !target.height ||
        std::uint64_t(target.width) * target.height > target.pixels.size() / 4) return false;
    track_detail::Coverage coverage(target);
    const LocalPoint viewport{double(target.width), double(target.height)};
    const auto stats = clipTrack(path, camera, viewport, width / 2,
        [&](const ClippedEdge& edge) { coverage.addEdge(edge, width / 2); });
    return stats && coverage.blend(argb);
}

} // namespace mir
