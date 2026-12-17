/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <algorithm>
#include <cstdint>
#include <limits>
#include <list>
#include <optional>
#include <unordered_map>
#include <vector>

namespace mir {

struct TileBytes {
    std::uint64_t encoded{}, decoded{}, staging{}, gpu{};
    bool operator==(const TileBytes&) const = default;
};

struct TileLimits {
    std::uint64_t cpu, gpu;
    bool operator==(const TileLimits&) const = default;
};

struct TileRelease {
    std::uint64_t id;
    TileBytes bytes;
    bool operator==(const TileRelease&) const = default;
};

enum class TileUnpin { invalid, kept, released };

/// Owner-thread accounting. Pin each in-flight use until its completion.
class TileCache {
    using Id = std::uint64_t;
    using Releases = std::vector<TileRelease>;

    struct Entry {
        Id id;
        TileBytes bytes;
        std::uint64_t pins{};
        bool retired{};
    };

    using Queue = std::list<Entry>;
    using Position = Queue::iterator;

public:
    explicit TileCache(TileLimits limits) : limits_(limits) {}
    TileCache(const TileCache&) = delete;
    TileCache& operator=(const TileCache&) = delete;

    [[nodiscard]] TileBytes bytes() const { return bytes_; }
    [[nodiscard]] TileLimits peak() const { return peak_; }

    // Reserve before allocating. Apply releases first, except for the replaced
    // ID, which stays live through the overlap. Failure changes nothing.
    [[nodiscard]] std::optional<Releases> admit(
        Id id, TileBytes bytes, std::optional<Id> replaces = {}
    ) {
        if (index_.contains(id) || bytes == TileBytes{} || bytes.gpu > limits_.gpu) {
            return std::nullopt;
        }
        auto old = replaces ? active(*replaces) : queue_.end();
        if (replaces && old == queue_.end()) return std::nullopt;

        TileLimits target{limits_.cpu, limits_.gpu - bytes.gpu};
        for (auto size : {bytes.encoded, bytes.decoded, bytes.staging}) {
            if (size > target.cpu) return std::nullopt;
            target.cpu -= size;
        }
        Releases releases;
        if (!plan(target, old, releases)) return std::nullopt;
        if (replaces && !old->pins) releases.reserve(releases.size() + 1);

        Queue incoming;
        incoming.push_back({id, bytes});
        index_.emplace(id, incoming.begin());
        queue_.splice(queue_.end(), incoming);
        apply(releases);
        bytes_.encoded += bytes.encoded;
        bytes_.decoded += bytes.decoded;
        bytes_.staging += bytes.staging;
        bytes_.gpu += bytes.gpu;
        peak_.cpu = std::max(peak_.cpu, cpu(bytes_));
        peak_.gpu = std::max(peak_.gpu, bytes_.gpu);

        if (replaces) {
            old->retired = true;
            if (!old->pins) {
                releases.push_back({old->id, old->bytes});
                release(old, old->bytes);
            }
        }
        return releases;
    }

    // Best effort: pinned allocations can keep usage above the requested target.
    [[nodiscard]] Releases trim(TileLimits target) {
        Releases releases;
        plan(target, queue_.end(), releases);
        apply(releases);
        return releases;
    }

    bool touch(Id id) {
        auto entry = active(id);
        if (entry == queue_.end()) return false;
        queue_.splice(queue_.end(), queue_, entry);
        return true;
    }

    [[nodiscard]] bool pin(Id id) {
        auto entry = active(id);
        if (entry == queue_.end() || entry->pins == std::numeric_limits<std::uint64_t>::max()) {
            return false;
        }
        ++entry->pins;
        queue_.splice(queue_.end(), queue_, entry);
        return true;
    }

    [[nodiscard]] TileUnpin unpin(Id id) {
        auto found = index_.find(id);
        if (found == index_.end() || !found->second->pins) return TileUnpin::invalid;
        auto entry = found->second;
        if (--entry->pins || !entry->retired) return TileUnpin::kept;
        release(entry, entry->bytes);
        return TileUnpin::released;
    }

private:
    // Only admitted byte counts reach this sum.
    static std::uint64_t cpu(TileBytes bytes) {
        return bytes.encoded + bytes.decoded + bytes.staging;
    }

    Position active(Id id) {
        auto found = index_.find(id);
        if (found == index_.end() || found->second->retired) return queue_.end();
        return found->second;
    }

    bool plan(TileLimits target, Position protectedEntry, Releases& releases) const {
        TileLimits used{cpu(bytes_), bytes_.gpu};
        auto eligible = [&](auto entry) { return entry != protectedEntry && !entry->pins; };

        // GPU pressure requires whole victims. Only the remaining suffix can
        // contain eligible GPU-backed resources with redundant CPU copies.
        auto next = queue_.begin();
        while (used.gpu > target.gpu && next != queue_.end()) {
            auto entry = next++;
            if (!eligible(entry) || !entry->bytes.gpu) continue;
            releases.push_back({entry->id, entry->bytes});
            used.gpu -= entry->bytes.gpu;
            used.cpu -= cpu(entry->bytes);
        }
        for (; used.cpu > target.cpu && next != queue_.end(); ++next) {
            if (!eligible(next) || !next->bytes.gpu || !cpu(next->bytes)) continue;
            auto copies = next->bytes;
            copies.gpu = 0;
            releases.push_back({next->id, copies});
            used.cpu -= cpu(copies);
        }
        for (auto entry = queue_.begin(); used.cpu > target.cpu && entry != queue_.end(); ++entry) {
            if (!eligible(entry) || entry->bytes.gpu) continue;
            releases.push_back({entry->id, entry->bytes});
            used.cpu -= cpu(entry->bytes);
        }
        return used.cpu <= target.cpu && used.gpu <= target.gpu;
    }

    void apply(const Releases& releases) {
        for (const auto& item : releases) release(index_.at(item.id), item.bytes);
    }

    void release(Position entry, TileBytes bytes) {
        bytes_.encoded -= bytes.encoded;
        bytes_.decoded -= bytes.decoded;
        bytes_.staging -= bytes.staging;
        bytes_.gpu -= bytes.gpu;
        if (entry->bytes == bytes) {
            index_.erase(entry->id);
            queue_.erase(entry);
        } else {
            entry->bytes = {.gpu = entry->bytes.gpu};
        }
    }

    TileLimits limits_;
    TileBytes bytes_{};
    TileLimits peak_{};
    Queue queue_;
    std::unordered_map<Id, Position> index_;
};

} // namespace mir
