/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/mir.h>
#include <mir/symbol_motion.hpp>

#include <algorithm>
#include <cmath>
#include <deque>
#include <limits>
#include <memory>
#include <numbers>
#include <vector>

namespace mir {

struct SymbolFrameKey {
    std::uint64_t generation, revision;
    bool operator==(const SymbolFrameKey&) const = default;
};

struct SymbolBox {
    double left{}, top{}, right{}, bottom{};
    [[nodiscard]] bool valid() const {
        return left < right && top < bottom && std::isfinite(left) && std::isfinite(top)
            && std::isfinite(right) && std::isfinite(bottom);
    }
};

struct PlacedSymbol {
    Symbol symbol;
    SymbolBox box;
    LocalPoint anchor;
    double cosine, sine;

    [[nodiscard]] LocalPoint project(LocalPoint local) const {
        return {anchor.x + symbol.pose.scale * (cosine * local.x - sine * local.y),
                anchor.y + symbol.pose.scale * (sine * local.x + cosine * local.y)};
    }

    [[nodiscard]] bool contains(LocalPoint screen) const {
        if (symbol.pose.alpha == 0 || symbol.pose.scale == 0) return false;
        // Compare axis-aligned edges in screen space to keep even adjacent doubles distinct.
        if (cosine == 0 || sine == 0) {
            const auto first = project({box.left, box.top});
            const auto last = project({box.right, box.bottom});
            const auto between = [](double x, double a, double b) {
                return a < b ? a <= x && x < b : b < x && x <= a;
            };
            return between(screen.x, first.x, last.x) && between(screen.y, first.y, last.y);
        }
        const double dx = screen.x - anchor.x, dy = screen.y - anchor.y;
        const double x = cosine * dx + sine * dy;
        const double y = cosine * dy - sine * dx;
        // Bound the rounding from translating a rotated point to the viewport and back.
        const double error = 4 * std::numeric_limits<double>::epsilon() *
            std::max({std::abs(screen.x), std::abs(screen.y), std::abs(anchor.x), std::abs(anchor.y)});
        const auto inside = [&](double value, double low, double high) {
            return value >= low * symbol.pose.scale - error && value < high * symbol.pose.scale - error;
        };
        return inside(x, box.left, box.right) && inside(y, box.top, box.bottom);
    }
};

struct SymbolFrame {
    SymbolFrameKey key;
    std::int64_t time;
    mir_camera_snapshot camera;
    LocalPoint viewport;
    std::vector<PlacedSymbol> items;
};

using SymbolSnapshot = std::shared_ptr<const SymbolFrame>;

class SymbolLayer {
public:
    [[nodiscard]] std::optional<std::size_t> apply(std::span<const Symbol> inserted,
            std::span<const Symbol> updated, std::span<const SymbolId> removed) {
        std::size_t cancelled = 0;
        for (const auto& value : updated) {
            if (motions_.contains(value.id) && *store_.find(value.id) == value) ++cancelled;
        }
        auto changed = store_.apply(inserted, updated, removed);
        if (!changed) return {};
        for (auto id : removed) motions_.erase(id);
        for (const auto& value : updated) motions_.erase(value.id);
        return *changed + cancelled;
    }

    [[nodiscard]] bool animate(SymbolId id, PlanePoint position, SymbolPose pose,
                               std::int64_t now, std::int64_t duration) {
        const auto* base = store_.find(id);
        if (!base || now < clock_) return false;
        auto found = motions_.find(id);
        SymbolMotion next = found == motions_.end() ? SymbolMotion(*base) : found->second;
        if (!next.retarget(position, pose, now, duration)) return false;
        auto target = *base;
        target.position = position;
        target.pose = pose;
        if (next.active(now)) motions_.insert_or_assign(id, next);
        else motions_.erase(id);
        store_.replace(target);
        clock_ = now;
        return true;
    }

    [[nodiscard]] bool active(std::int64_t now) const {
        for (const auto& [id, motion] : motions_) if (motion.active(now)) return true;
        return false;
    }

    template<class Geometry>
    [[nodiscard]] SymbolSnapshot sample(SymbolFrameKey key, std::int64_t now,
            mir_camera_snapshot camera, LocalPoint viewport, Geometry&& geometry) {
        mir_screen_point zero{};
        if (!key.generation || !key.revision || now < clock_ || now < camera.timestamp_nanos ||
            !(viewport.x > 0 && viewport.y > 0) || !finite(viewport) ||
            mir_camera_project(&camera, camera.center, &zero) != MIR_OK) return {};
        auto frame = std::make_shared<SymbolFrame>(SymbolFrame{key, now, camera, viewport, {}});
        bool valid = true;
        store_.forEachOrdered([&](const Symbol& base) {
            if (!valid) return;
            auto current = motions_.find(base.id);
            const auto value = current == motions_.end() ? std::optional{base} : current->second.sample(now);
            valid = value && place(*frame, *value, geometry(*value));
        });
        if (!valid) return {};
        std::erase_if(motions_, [now](const auto& entry) { return !entry.second.active(now); });
        clock_ = now;
        return frame;
    }

private:
    static bool finite(LocalPoint p) { return std::isfinite(p.x) && std::isfinite(p.y); }

    static bool place(SymbolFrame& frame, const Symbol& symbol, SymbolBox box) {
        if (!box.valid()) return false;
        if (symbol.pose.scale == 0 || symbol.pose.alpha == 0) return true;
        const auto& [x, y] = symbol.position;
        mir_screen_point p{};
        if (mir_camera_project(&frame.camera, {x.tile, y.tile, x.fraction, y.fraction}, &p) != MIR_OK)
            return false;
        const LocalPoint anchor{p.x + frame.viewport.x / 2, p.y + frame.viewport.y / 2};
        // Quarter turns must keep half-open hit boundaries exact.
        int quadrant;
        const double angle = std::remquo(symbol.pose.rotationDegrees, 90., &quadrant) * (std::numbers::pi / 180.);
        const double c = std::cos(angle), s = std::sin(angle);
        const LocalPoint axes[]{{c, s}, {-s, c}, {-c, -s}, {s, -c}};
        const auto axis = axes[(quadrant % 4 + 4) % 4];
        PlacedSymbol item{symbol, box, anchor, axis.x, axis.y};
        for (auto u : {box.left, box.right})
            for (auto v : {box.top, box.bottom}) if (!finite(item.project({u, v}))) return false;
        frame.items.push_back(item);
        return true;
    }

    SymbolStore store_;
    std::map<SymbolId, SymbolMotion> motions_;
    std::int64_t clock_{};
};

enum class PickPolicy { Strict, Approximate };

struct SymbolPick {
    SymbolFrameKey key;
    bool confirmed;
    std::optional<SymbolId> hit;
};

// One owner thread per surface. Only submit snapshots accepted by the renderer.
class SymbolHistory {
public:
    explicit SymbolHistory(std::size_t capacity) : capacity_(capacity) {}

    [[nodiscard]] bool attach(std::uint64_t generation) {
        if (!capacity_ || generation <= generation_) return false;
        detach();
        generation_ = generation;
        attached_ = true;
        return true;
    }

    void detach() {
        frames_.clear();
        latest_ = resolved_ = displayed_ = 0;
        attached_ = false;
    }

    [[nodiscard]] bool submit(SymbolSnapshot frame) {
        if (!frame || !attached_ || frame->key.generation != generation_ ||
            frame->key.revision <= latest_) return false;
        frames_.push_back(std::move(frame));
        latest_ = frames_.back()->key.revision;
        if (frames_.size() > capacity_) frames_.pop_front();
        return true;
    }

    [[nodiscard]] bool confirm(SymbolFrameKey key) {
        if (!pending(key)) return false;
        resolved_ = displayed_ = key.revision;
        return true;
    }

    // A verified drop leaves the preceding display intact.
    [[nodiscard]] bool dropped(SymbolFrameKey key) {
        if (!pending(key)) return false;
        std::erase_if(frames_, [key](const auto& frame) { return frame->key == key; });
        return true;
    }

    // An unresolved presentation can no longer be reconstructed. Older evidence
    // must not resurrect a previously displayed pose.
    [[nodiscard]] bool lost(SymbolFrameKey key) {
        if (!pending(key)) return false;
        resolved_ = key.revision;
        displayed_ = 0;
        return true;
    }

    [[nodiscard]] std::optional<SymbolPick> pick(std::uint64_t generation, LocalPoint screen,
                                                PickPolicy policy = PickPolicy::Strict) const {
        if (!attached_ || generation != generation_ || !std::isfinite(screen.x) || !std::isfinite(screen.y))
            return {};
        const bool strict = policy == PickPolicy::Strict;
        const auto* frame = find(strict ? displayed_ : latest_);
        if (!frame) return {};
        SymbolPick result{frame->key, strict, {}};
        if (screen.x < 0 || screen.y < 0 || screen.x >= frame->viewport.x || screen.y >= frame->viewport.y)
            return result;
        for (auto it = frame->items.rbegin(); it != frame->items.rend(); ++it) {
            if (it->contains(screen)) {
                result.hit = it->symbol.id;
                break;
            }
        }
        return result;
    }

private:
    const SymbolFrame* find(std::uint64_t revision) const {
        for (const auto& frame : frames_) if (frame->key.revision == revision) return frame.get();
        return nullptr;
    }

    bool pending(SymbolFrameKey key) const {
        return attached_ && key.generation == generation_ && key.revision > resolved_ && find(key.revision);
    }

    std::size_t capacity_;
    std::deque<SymbolSnapshot> frames_;
    std::uint64_t generation_{}, latest_{}, resolved_{}, displayed_{};
    bool attached_{};
};

} // namespace mir
