/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/raster/tile_requests.hpp>

#include <algorithm>
#include <cstddef>
#include <cstdint>
#include <optional>
#include <span>
#include <vector>

namespace mir {

// Half-open world coordinates in level-52 tiles. Keep the integer origin
// until subtracting the source tile origin for texture sampling.
struct FallbackRect {
    std::int64_t left{}, top{}, right{1LL << 52}, bottom{1LL << 52};
    bool operator==(const FallbackRect&) const = default;
};

struct TileRegion {
    TileKey key;
    FallbackRect clip{};
};

struct ReadyTile {
    TileKey key;
    std::uint64_t revision;
    bool transparent{};
};

struct TileFragment {
    TileKey key;
    FallbackRect clip;
    bool transparent;
};

struct FallbackLimits {
    std::size_t maxCoverage{256}, maxReady{256}, maxFragments{1024};
    std::size_t maxGaps{1024};
};

namespace fallback {

inline bool empty(FallbackRect r) {
    return r.left >= r.right || r.top >= r.bottom;
}

inline FallbackRect intersect(FallbackRect a, FallbackRect b) {
    return {std::max(a.left, b.left), std::max(a.top, b.top),
            std::min(a.right, b.right), std::min(a.bottom, b.bottom)};
}

inline std::optional<FallbackRect> extent(const TileRegion& region) {
    const auto& [layer, level, x, y] = region.key;
    if (level < 0 || level > 52) return {};
    const auto count = 1LL << level;
    if (x < 0 || y < 0 || x >= count || y >= count) return {};
    const auto side = 1LL << (52 - level);
    return intersect(region.clip, {x * side, y * side, (x + 1) * side, (y + 1) * side});
}

struct Candidate {
    const ReadyTile* tile;
    FallbackRect clip;
    int priority;
};

// Keep a disjoint union. Adding a source region first removes any duplicate
// area. Claiming a ready tile removes its area even when it is transparent.
class Gaps {
public:
    explicit Gaps(std::size_t limit) : limit_(limit) {}

    bool include(FallbackRect region) {
        if (!subtract(region, [](FallbackRect) { return true; })) return false;
        if (gaps_.size() == limit_) return false;
        gaps_.push_back(region);
        return true;
    }

    const std::vector<FallbackRect>& regions() const { return gaps_; }

    bool filled() const { return gaps_.empty(); }

    template<class Emit>
    bool subtract(FallbackRect region, Emit emit) {
        next_.clear();
        for (auto gap : gaps_) {
            const auto part = intersect(gap, region);
            if (empty(part)) {
                if (!append(gap)) return false;
                continue;
            }
            if (!emit(part) ||
                !append({gap.left, gap.top, gap.right, part.top}) ||
                !append({gap.left, part.bottom, gap.right, gap.bottom}) ||
                !append({gap.left, part.top, part.left, part.bottom}) ||
                !append({part.right, part.top, gap.right, part.bottom})) return false;
        }
        gaps_.swap(next_);
        return true;
    }

private:
    bool append(FallbackRect r) {
        if (empty(r)) return true;
        if (next_.size() == limit_) return false;
        next_.push_back(r);
        return true;
    }

    std::size_t limit_;
    std::vector<FallbackRect> gaps_, next_;
};

} // namespace fallback

/// Plan one canonical XYZ target. Supply the current source's actual coverage
/// (including the target) and a bounded snapshot of resident tiles. Unlisted
/// areas stay blank. Prefer exact data, then nearest descendants, then nearest
/// ancestors. Invalid targets and exhausted budgets return no partial plan.
[[nodiscard]] inline std::optional<std::vector<TileFragment>> planTileFallback(
    const TileRegion& target, std::uint64_t revision,
    std::span<const TileRegion> coverage, std::span<const ReadyTile> ready,
    FallbackLimits limits = {}
) {
    const auto visible = fallback::extent(target);
    if (!visible || coverage.size() > limits.maxCoverage || ready.size() > limits.maxReady) return {};

    const auto exact = std::find_if(ready.begin(), ready.end(), [&](const ReadyTile& entry) {
        return entry.revision == revision && entry.key == target.key;
    });
    // With an exact hit the disjoint union is the output. No fallback gaps are needed.
    fallback::Gaps gaps(exact != ready.end() ? limits.maxFragments : limits.maxGaps);
    std::vector<fallback::Candidate> candidates;
    for (const auto& source : coverage) {
        if (source.key.layer != target.key.layer) continue;
        const auto bounds = fallback::extent(source);
        if (!bounds) continue;
        const auto clip = fallback::intersect(*visible, *bounds);
        if (fallback::empty(clip)) continue;
        if (source.key == target.key && !gaps.include(clip)) return {};

        if (exact != ready.end()) continue;
        const auto tile = std::find_if(ready.begin(), ready.end(), [&](const ReadyTile& entry) {
            return entry.revision == revision && entry.key == source.key;
        });
        if (tile == ready.end()) continue;
        const int delta = source.key.level - target.key.level;
        candidates.push_back({&*tile, clip, delta >= 0 ? delta : 52 - delta});
    }

    std::sort(candidates.begin(), candidates.end(), [](const auto& a, const auto& b) {
        return a.priority < b.priority;
    });
    std::vector<TileFragment> plan;
    if (exact != ready.end()) {
        for (auto clip : gaps.regions()) plan.push_back({exact->key, clip, exact->transparent});
        return plan;
    }
    for (const auto& candidate : candidates) {
        if (gaps.filled()) break;
        if (!gaps.subtract(candidate.clip, [&](FallbackRect clip) {
            if (plan.size() == limits.maxFragments) return false;
            plan.push_back({candidate.tile->key, clip, candidate.tile->transparent});
            return true;
        })) return {};
    }
    return plan;
}

} // namespace mir
