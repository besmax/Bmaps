/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/tile_plan.hpp>

#include <algorithm>
#include <bitset>
#include <cmath>
#include <cstdint>
#include <limits>
#include <set>
#include <utility>

namespace mir {
namespace {

using Index = std::int64_t;

bool ordered(TileBounds bounds) {
    return bounds.minX <= bounds.maxX && bounds.minY <= bounds.maxY;
}

const TileLevelView* selectLevel(std::span<const TileLevelView> levels, double desiredLod,
                                 std::optional<int> forcedLevel) {
    std::bitset<64> seen;
    if (levels.size() > seen.size() || !std::isfinite(desiredLod)) return nullptr;
    const auto target = std::clamp(desiredLod, 0., 63.);
    const TileLevelView* best = nullptr;
    double bestDistance = std::numeric_limits<double>::infinity();
    for (const auto& view : levels) {
        const int level = view.level;
        const auto index = static_cast<std::size_t>(level);
        if (index >= seen.size() || seen[index] || !ordered(view.visible)) return nullptr;
        seen.set(index);
        if (forcedLevel && level != *forcedLevel) continue;
        const double distance = std::abs(target - level);
        if (!best || distance < bestDistance || (distance == bestDistance && level > best->level)) {
            best = &view;
            bestDistance = distance;
        }
    }
    return best;
}

// Jump directly to a covered column, even when the viewport spans the
// signed range. Neither a world origin nor a viewport width need fit in Index.
std::optional<Index> coveredColumn(const TileMatrix& matrix, TileBounds area, Index x, Index end) {
    const auto address = matrix.address(x, area.minY);
    if (!address) {
        if (x < 0 && area.minX <= end) return area.minX;
        return {};
    }
    Index step = area.minX - address->x;
    if (address->x > area.maxX) {
        // Only a wrapping matrix admits the column before its origin.
        if (!matrix.address(-1, area.minY)) return {};
        step += matrix.bounds().maxX + 1;
    }
    if (step <= 0) return x;
    if (x > std::numeric_limits<Index>::max() - step || x + step > end) return {};
    return x + step;
}

class Planner {
public:
    Planner(const TileLevelView& view, TilePlanLimits limits)
        : view_(view), limits_(limits), plan_{view.level, {}} {}

    std::optional<TilePlan> run() {
        for (const auto& area : view_.coverage) {
            if (!charge()) break;
            const auto bounds = view_.matrix.bounds();
            if (!ordered(area) || area.minX < bounds.minX || area.minY < bounds.minY ||
                area.maxX > bounds.maxX || area.maxY > bounds.maxY) return {};
            visit(area);
            if (plan_.truncated) break;
        }
        return std::move(plan_);
    }

private:
    bool charge() {
        if (plan_.work == limits_.maxWork) {
            plan_.truncated = true;
            return false;
        }
        ++plan_.work;
        return true;
    }

    bool emit(Index x, Index y) {
        if (!charge()) return false;
        if (seen_.contains({x, y})) return true;
        if (plan_.tiles.size() == limits_.maxTiles) {
            plan_.truncated = true;
            return false;
        }
        seen_.emplace(x, y);
        const auto& matrix = view_.matrix;
        plan_.tiles.push_back({{x, y}, *matrix.address(x, y), *matrix.dimensions(x, y)});
        return true;
    }

    void visit(TileBounds area) {
        const auto visible = view_.visible;
        const Index top = std::max(area.minY, visible.minY);
        const Index bottom = std::min(area.maxY, visible.maxY);
        if (top > bottom) return;
        auto x = coveredColumn(view_.matrix, area, visible.minX, visible.maxX);
        while (x) {
            for (Index y = top; ; ++y) {
                if (!emit(*x, y)) return;
                if (y == bottom) break;
            }
            if (*x == visible.maxX) return;
            x = coveredColumn(view_.matrix, area, *x + 1, visible.maxX);
        }
    }

    const TileLevelView& view_;
    TilePlanLimits limits_;
    TilePlan plan_;
    std::set<std::pair<Index, Index>> seen_;
};

} // namespace

std::optional<TilePlan> planVisibleTiles(std::span<const TileLevelView> levels, double desiredLod,
                                         std::optional<int> forcedLevel, TilePlanLimits limits) {
    const auto* view = selectLevel(levels, desiredLod, forcedLevel);
    if (!view) return {};
    return Planner(*view, limits).run();
}

} // namespace mir
