/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_plan.hpp>

#include <algorithm>
#include <array>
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

using LevelIndex = std::array<const TileLevelView*, 64>;

const TileLevelView* indexLevels(std::span<const TileLevelView> levels, double desiredLod,
                                 std::optional<int> forcedLevel, LevelIndex& byLevel) {
    if (levels.size() > byLevel.size() || !std::isfinite(desiredLod)) return nullptr;
    const auto target = std::clamp(desiredLod, 0., 63.);
    const TileLevelView* best = nullptr;
    double bestDistance = std::numeric_limits<double>::infinity();
    for (const auto& view : levels) {
        const int level = view.level;
        const auto index = static_cast<std::size_t>(level);
        if (index >= byLevel.size() || byLevel[index] || !ordered(view.visible)) return nullptr;
        byLevel[index] = &view;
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

class LevelPlanner {
public:
    LevelPlanner(const TileLevelView& view, TilePlanLimits limits, TilePlan& plan)
        : view_(view), limits_(limits), plan_(plan) {}

    bool append() {
        for (const auto& area : view_.coverage) {
            if (!charge()) break;
            const auto bounds = view_.matrix.bounds();
            if (!ordered(area) || area.minX < bounds.minX || area.minY < bounds.minY ||
                area.maxX > bounds.maxX || area.maxY > bounds.maxY) return false;
            visit(area);
            if (plan_.truncated) break;
        }
        return true;
    }

    bool coversView() const {
        if (seen_.empty()) return false;
        const auto bounds = view_.matrix.bounds();
        auto visible = view_.visible;
        if (!view_.matrix.address(-1, bounds.minY)) {
            visible.minX = std::max(visible.minX, bounds.minX);
            visible.maxX = std::min(visible.maxX, bounds.maxX);
        }
        const auto top = std::max(visible.minY, bounds.minY);
        const auto bottom = std::min(visible.maxY, bounds.maxY);
        const auto rows = static_cast<std::uint64_t>(bottom - top) + 1;
        // Every distinct placement lies in this grid. Compare column spans
        // without forming a possibly 2^64-wide viewport or multiplying extents.
        const auto span = static_cast<std::uint64_t>(visible.maxX) -
                          static_cast<std::uint64_t>(visible.minX);
        const auto count = seen_.size();
        return count >= rows && count % rows == 0 && count / rows - 1 == span;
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
        if (plan_.tiles.size() == limits_.maxTiles - plan_.fallbacks.size()) {
            plan_.truncated = true;
            return false;
        }
        seen_.emplace(x, y);
        const auto& matrix = view_.matrix;
        const PlannedTile tile{{x, y}, *matrix.address(x, y), *matrix.dimensions(x, y)};
        if (plan_.tiles.empty()) plan_.level = view_.level;
        if (view_.level == plan_.level) plan_.tiles.push_back(tile);
        else plan_.fallbacks.push_back({view_.level, tile});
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
    TilePlan& plan_;
    std::set<std::pair<Index, Index>> seen_;
};

} // namespace

std::optional<TilePlan> planVisibleTiles(std::span<const TileLevelView> levels, double desiredLod,
                                         std::optional<int> forcedLevel, TilePlanLimits limits) {
    LevelIndex byLevel{};
    const auto* start = indexLevels(levels, desiredLod, forcedLevel, byLevel);
    if (!start) return {};
    TilePlan plan{start->level, {}};
    for (int level = start->level; level >= 0; --level) {
        const auto* view = byLevel[static_cast<std::size_t>(level)];
        if (!view) continue;
        LevelPlanner planner(*view, limits, plan);
        if (!planner.append()) return {};
        if (forcedLevel || plan.truncated || planner.coversView()) break;
    }
    return plan;
}

} // namespace mir
