/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/camera/plane.hpp>
#include <mir/core/session.hpp>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <compare>
#include <cstddef>
#include <cstdint>
#include <deque>
#include <map>
#include <memory>
#include <optional>
#include <span>
#include <stdexcept>
#include <string>
#include <utility>

namespace mir {

// Use the canonical source address, even for wrapped display instances.
struct TileKey {
    std::string layer;
    int level;
    std::int64_t x, y;
    auto operator<=>(const TileKey&) const = default;
};

enum class TilePriority { Uncovered, Detail, Prefetch };

struct TileDemand {
    TileKey key;
    TilePriority priority;
    LocalPoint offset{}; // From view center to this instance, in the motion coordinate system.
};

/// Completion identity passed back to the owner after a worker finishes source access.
/// The scheduler checks it against current demand before accepting the result.
class TileCompletion {
public:
    const TileKey& key() const { return id_->key; }

private:
    friend class TileRead;
    friend class TileRequests;
    struct Request {
        const TileKey key;
        const Session::Work work;
        std::atomic_bool cancelled{false};

        Request(const TileKey& key, Session::Work work) : key(key), work(work) {}
    };

    explicit TileCompletion(std::shared_ptr<Request> id) : id_(std::move(id)) {}
    std::shared_ptr<Request> id_;
};

/// Worker-side read for one tile. End source access with complete(), then return the
/// completion to the owner even when cancellation won the race.
class TileRead {
public:
    TileRead(TileRead&&) = default;
    TileRead& operator=(TileRead&&) = default;

    const TileKey& key() const { return id_->key; }
    bool cancelled() const { return id_->cancelled; }

    /// End source access before posting to the owner, including on cancellation.
    [[nodiscard]] TileCompletion complete() {
        if (!id_) throw std::logic_error("Read already completed");
        if (!token_.complete()) id_->cancelled = true;
        return TileCompletion(std::move(id_));
    }

private:
    friend class TileRequests;
    TileRead(std::shared_ptr<TileCompletion::Request> id, ReadToken token)
        : id_(std::move(id)), token_(std::move(token)) {}

    std::shared_ptr<TileCompletion::Request> id_;
    ReadToken token_;
};

/// Confined to the Session owner. Only TileRead crosses to a worker.
class TileRequests {
public:
    struct Limits {
        std::size_t queued, concurrent, prefetch;
    };

    TileRequests(Session& session, Limits limits) : session_(session), limits_(limits) {}
    TileRequests(const TileRequests&) = delete;
    TileRequests& operator=(const TileRequests&) = delete;

    ~TileRequests() {
        for (auto& [key, slot] : active_) {
            if (auto id = slot.id.lock()) id->cancelled = true;
        }
    }

    // Replace demand for this frame. Input order breaks ties within each tier.
    bool update(Session::Work work, std::span<const TileDemand> demands, LocalPoint motion = {}) {
        if (!session_.accepts(work)) return false;
        work_ = work;
        queue_.clear();
        reap();
        for (auto& [key, slot] : active_) slot.wanted = false;

        std::size_t visible = 0;
        for (auto priority : {TilePriority::Uncovered, TilePriority::Detail}) {
            for (const auto& demand : demands) {
                if (demand.priority == priority && select(demand, true)) ++visible;
            }
        }

        // Already retiring workers will free slots, so repeated frames need
        // only displace speculative reads that still compete with visible work.
        auto spare = limits_.concurrent - std::min(visible, limits_.concurrent);
        auto remaining = limits_.prefetch;
        for (const auto& demand : demands) {
            if (!remaining) break;
            if (demand.priority != TilePriority::Prefetch || !ahead(demand.offset, motion)) continue;
            if (select(demand, spare != 0)) {
                if (spare) --spare;
                --remaining;
            }
        }
        for (auto& [key, slot] : active_) {
            if (slot.wanted) continue;
            if (auto id = slot.id.lock()) id->cancelled = true;
        }
        return true;
    }

    [[nodiscard]] std::optional<TileRead> next() {
        if (!session_.accepts(work_)) return {};
        reap();
        if (active_.size() >= limits_.concurrent) return {};
        std::size_t prefetch = 0;
        for (const auto& [key, slot] : active_) {
            if (slot.prefetch) ++prefetch;
        }
        auto it = std::find_if(queue_.begin(), queue_.end(), [&](const auto& demand) {
            if (demand.priority == TilePriority::Prefetch && prefetch >= limits_.prefetch) return false;
            return !active_.contains(demand.key);
        });
        if (it == queue_.end()) return {};

        auto id = std::make_shared<Request>(it->key, work_);
        auto token = session_.beginRead(work_, [weak = std::weak_ptr(id)] {
            if (auto request = weak.lock()) request->cancelled = true;
        });
        if (!token) return {};
        active_.emplace(it->key, Slot{id, true, it->priority == TilePriority::Prefetch});
        queue_.erase(it);
        return TileRead(std::move(id), std::move(token));
    }

    // Object identity is the request ID, unique even across scheduler instances.
    [[nodiscard]] bool accept(const TileCompletion& completion) {
        const auto& id = completion.id_;
        if (!id) return false;
        const bool current = session_.accepts(id->work) && id->work == work_;
        auto slot = active_.find(id->key);
        if (slot == active_.end() || slot->second.id.lock() != id) return false;
        active_.erase(slot);
        return current && !id->cancelled;
    }

private:
    using Request = TileCompletion::Request;
    struct Slot {
        std::weak_ptr<Request> id;
        bool wanted;
        bool prefetch;
    };

    static bool ahead(LocalPoint offset, LocalPoint motion) {
        const auto dot = offset.x * motion.x + offset.y * motion.y;
        return std::isfinite(dot) && dot > 0;
    }

    bool select(const TileDemand& demand, bool retain) {
        const auto& key = demand.key;
        if (key.layer.empty() || key.level < 0 || key.level > 63 || key.x < 0 || key.y < 0) return false;
        auto slot = active_.find(key);
        if (slot != active_.end()) {
            if (slot->second.wanted) return false;
            auto id = slot->second.id.lock();
            if (retain && id && id->work == work_ && !id->cancelled) {
                slot->second.wanted = true;
                slot->second.prefetch = demand.priority == TilePriority::Prefetch;
                return true;
            }
        }
        if (queue_.size() >= limits_.queued) return false;
        if (std::any_of(queue_.begin(), queue_.end(), [&](const auto& item) { return item.key == key; })) {
            return false;
        }
        queue_.push_back(demand);
        return true;
    }

    void reap() {
        std::erase_if(active_, [](const auto& entry) { return entry.second.id.expired(); });
    }

    Session& session_;
    const Limits limits_;
    Session::Work work_{};
    std::deque<TileDemand> queue_;
    std::map<TileKey, Slot> active_;
};

} // namespace mir
