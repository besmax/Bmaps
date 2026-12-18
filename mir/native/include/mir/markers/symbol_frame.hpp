/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/mir.h>
#include <mir/markers/marker_clip.hpp>
#include <mir/markers/scene_motion.hpp>

#include <algorithm>
#include <cmath>
#include <deque>
#include <limits>
#include <memory>
#include <numbers>
#include <vector>

namespace mir {

/// Surface generation and frame revision identifying one submitted symbol snapshot.
struct SymbolFrameKey {
    std::uint64_t generation, revision;
    bool operator==(const SymbolFrameKey&) const = default;
};

struct MarkerPart {
    SymbolArtwork artwork;
    MarkerClip clip;
};

struct SymbolFrame {
    SymbolFrameKey key;
    std::int64_t time;
    mir_camera_snapshot camera;
    LocalPoint viewport;
    std::vector<PlacedSymbol> items;
    std::vector<MarkerClip> clips;
};

using SymbolSnapshot = std::shared_ptr<const SymbolFrame>;

/// Applies stable-ID symbol edits and motions, then projects them into immutable frame snapshots.
/// Use the same snapshot and clipping geometry for submission and picking.
class SymbolLayer {
public:
    [[nodiscard]] std::optional<std::size_t> apply(std::span<const Symbol> inserted,
            std::span<const Symbol> updated, std::span<const SymbolId> removed) {
        std::size_t cancelled = 0;
        for (const auto& value : updated) {
            if ((motions_.contains(value.id) || scenes_.contains(value.id)) && *store_.find(value.id) == value) ++cancelled;
        }
        auto changed = store_.apply(inserted, updated, removed);
        if (!changed) return {};
        for (auto id : removed) clearMotion(id);
        for (const auto& value : updated) clearMotion(value.id);
        return *changed + cancelled;
    }

    [[nodiscard]] bool animate(SymbolId id, PlanePoint position, SymbolPose pose,
                               std::int64_t now, std::int64_t duration) {
        const auto* base = store_.find(id);
        if (!base || now < clock_) return false;
        if (scenes_.contains(id))
            return transition({id, base->z, position, pose, base->artwork}, now, {duration});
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

    [[nodiscard]] bool transition(Symbol target, std::int64_t now, SceneTiming timing) {
        const auto* base = store_.find(target.id);
        if (!base || now < clock_) return false;
        const auto previous = motions_.find(target.id);
        const auto initial = previous == motions_.end() ? std::optional{*base} : previous->second.sample(now);
        if (!initial) return false;
        auto found = scenes_.find(target.id);
        SceneMotion next = found == scenes_.end() ? SceneMotion(*initial) : found->second;
        if (!next.retarget(target, 1, now, timing)) return false;
        if (next.active(now)) scenes_.insert_or_assign(target.id, next);
        else scenes_.erase(target.id);
        motions_.erase(target.id);
        store_.replace(target);
        clock_ = now;
        return true;
    }

    [[nodiscard]] bool cancel(SymbolId id, std::int64_t now) {
        if (now < clock_ || !store_.find(id)) return false;
        if (auto scene = scenes_.find(id); scene != scenes_.end()) {
            auto current = scene->second.sample(now);
            if (!current) return false;
            // Freeze the displayed mixture but keep its destination for the next pose-only command.
            current->symbol.artwork = current->imageCount == 1
                ? current->images[0].artwork : scene->second.target_.artwork;
            store_.replace(current->symbol);
            if (current->imageCount == 1) scenes_.erase(scene);
            else if (!scene->second.cancel(now)) return false;
        } else if (auto motion = motions_.find(id); motion != motions_.end()) {
            auto current = motion->second.sample(now);
            if (!current) return false;
            store_.replace(*current);
            motions_.erase(motion);
        }
        clock_ = now;
        return true;
    }

    // Batched host events can predate an already sampled frame. Never rewind that pose.
    [[nodiscard]] bool animateFromInput(SymbolId id, PlanePoint position, SymbolPose pose,
                                        std::int64_t input, std::int64_t duration) {
        return input >= 0 && animate(id, position, pose, std::max(input, clock_), duration);
    }

    [[nodiscard]] bool active(std::int64_t now) const {
        for (const auto& [id, scene] : scenes_) if (scene.active(now)) return true;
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
        auto frame = std::make_shared<SymbolFrame>(SymbolFrame{key, now, camera, viewport, {}, {}});
        bool valid = true;
        store_.forEachOrdered([&](const Symbol& base) {
            if (!valid) return;
            if (const auto scene = scenes_.find(base.id); scene != scenes_.end()) {
                const auto state = scene->second.at(now);
                valid = state && state->draw([&](const Symbol& part) {
                    return place(*frame, part, geometry(part));
                });
                return;
            }
            auto current = motions_.find(base.id);
            const auto value = current == motions_.end() ? std::optional{base} : current->second.sample(now);
            valid = value && place(*frame, *value, geometry(*value));
        });
        if (!valid) return {};
        // A cancelled crossfade retains its frozen mixture without requesting frames.
        std::erase_if(scenes_, [now](const auto& entry) {
            return entry.second.timing_.duration > 0 && !entry.second.active(now);
        });
        std::erase_if(motions_, [now](const auto& entry) { return !entry.second.active(now); });
        clock_ = now;
        return frame;
    }

private:
    void clearMotion(SymbolId id) {
        motions_.erase(id);
        scenes_.erase(id);
    }

    static bool finite(LocalPoint p) { return std::isfinite(p.x) && std::isfinite(p.y); }

    static bool place(SymbolFrame& frame, Symbol symbol, std::span<const MarkerPart> parts) {
        for (const auto& part : parts) {
            symbol.artwork = part.artwork;
            if (!place(frame, symbol, part.clip)) return false;
        }
        return true;
    }

    static bool place(SymbolFrame& frame, const Symbol& symbol, const MarkerClip& clip) {
        const auto count = frame.items.size();
        const auto& box = clip.imageBox;
        const float scale = float(symbol.pose.scale);
        if (!markerExtentVisible(float((box.right - box.left) / 2), scale) ||
            !markerExtentVisible(float((box.bottom - box.top) / 2), scale)) return true;
        if (!place(frame, symbol, box)) return false;
        if (count != frame.items.size()) frame.clips.push_back(clip);
        return true;
    }

    static bool place(SymbolFrame& frame, const Symbol& symbol, SymbolBox box) {
        if (!box.valid()) return false;
        if (symbol.pose.scale == 0 || markerOpacity(symbol) == 0) return true;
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
    std::map<SymbolId, SceneMotion> scenes_;
    std::int64_t clock_{};
};

enum class PickPolicy { Strict, Approximate };

struct SymbolPick {
    SymbolFrameKey key;
    bool confirmed;
    std::optional<SymbolId> hit;
};

/// One owner thread per surface. Only submit snapshots accepted by the renderer.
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
        if (!frame->clips.empty() && frame->clips.size() != frame->items.size()) return {};
        for (auto i = frame->items.size(); i-- > 0;) {
            const auto& item = frame->items[i];
            if (frame->clips.empty() ? item.contains(screen) : frame->clips[i].hit(item, screen)) {
                result.hit = item.symbol.id;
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
