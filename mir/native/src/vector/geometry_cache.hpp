/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "geometry_tile.hpp"
#include <mir/raster/tile_cache.hpp>
#include <mir/raster/tile_requests.hpp>

namespace mir::mvt {

struct GeometryKey {
    TileKey tile;
    std::uint64_t revision, variant;
    auto operator<=>(const GeometryKey&) const = default;
};

/// Single render owner. Borrowed buffers survive through the last submitted fence.
/// Charge the upload budget even on failure to bound failed attempts per frame.
template<class Buffer>
class GeometryCache {
    using Size = std::uint64_t;
    struct Entry {
        std::unique_ptr<const GeometryTile> tile;
        Size charge;
        std::unique_ptr<Buffer> buffer;
        Size gpu{}, staging{}, uploaded{}, lastUse{}, recent{};
        bool retired{};
    };
    using Entries = std::map<GeometryKey, Entry>;

public:
    GeometryCache(TileLimits limits, Size staging, Size uploads)
        : limits_(limits), stagingLimit_(staging), uploadLimit_(uploads) {}

    Size cpuBytes() const { return cpu_; }
    Size gpuBytes() const { return gpu_; }
    Size stagingBytes() const { return staging_; }

    bool begin(Size device, Size fence) {
        if (!device || (device_ && device != device_) || fence <= frame_) return false;
        device_ = device;
        frame_ = fence;
        uploaded_ = 0;
        return true;
    }

    bool store(const GeometryKey& key, std::unique_ptr<const GeometryTile> tile, bool cancelled) {
        if (cancelled || !tile) return false;
        if (auto existing = entries_.find(key); existing != entries_.end()) {
            // The same revision and variant can reuse an immutable, still pinned allocation.
            if (!existing->second.retired) return false;
            existing->second.retired = false;
            existing->second.recent = ++clock_;
            return true;
        }
        const Size charge = sizeof(typename Entries::value_type) + key.tile.layer.size() + tile->chargedBytes();
        if (charge > limits_.cpu) return false;
        if (cpu_ > limits_.cpu - charge && !canFree(cpu_ - (limits_.cpu - charge), false)) return false;
        while (cpu_ > limits_.cpu - charge) {
            auto victim = oldest(false, nullptr);
            if (victim == entries_.end()) return false;
            erase(victim);
        }
        auto& entry = entries_.emplace(key, Entry{std::move(tile), charge, {}}).first->second;
        entry.recent = ++clock_;
        cpu_ += charge;
        return true;
    }

    /// The caller must finish reading before a subsequent mutation.
    const GeometryTile* find(const GeometryKey& key) {
        auto it = entries_.find(key);
        if (it == entries_.end() || it->second.retired) return nullptr;
        it->second.recent = ++clock_;
        return it->second.tile.get();
    }

    template<class Upload>
    const Buffer* acquire(const GeometryKey& key, Size staging, Size bytes, Upload upload) {
        auto it = entries_.find(key);
        if (frame_ <= completed_ || it == entries_.end() || it->second.retired) return nullptr;
        auto& entry = it->second;
        if (!entry.buffer) {
            if (!bytes || bytes > limits_.gpu || bytes > uploadLimit_ - uploaded_ ||
                staging > stagingLimit_ - staging_) return nullptr;
            if (gpu_ > limits_.gpu - bytes && !canFree(gpu_ - (limits_.gpu - bytes), true)) return nullptr;
            while (gpu_ > limits_.gpu - bytes) {
                auto victim = oldest(true, &entry);
                if (victim == entries_.end()) return nullptr;
                release(victim->second);
            }
            uploaded_ += bytes;
            entry.buffer = upload(*entry.tile);
            if (!entry.buffer) return nullptr;
            entry.uploaded = frame_;
            gpu_ += entry.gpu = bytes;
            staging_ += entry.staging = staging;
        }
        entry.lastUse = frame_;
        entry.recent = ++clock_;
        return entry.buffer.get();
    }

    void complete(Size device, Size fence) {
        if (device != device_ || fence <= completed_ || fence > frame_) return;
        completed_ = fence;
        for (auto it = entries_.begin(); it != entries_.end();) {
            auto& e = it->second;
            if (e.uploaded <= fence) {
                staging_ -= e.staging;
                e.staging = 0;
            }
            if (e.retired && e.lastUse <= fence) it = erase(it);
            else ++it;
        }
    }

    void trim() {
        for (auto it = entries_.begin(); it != entries_.end();) {
            if (it->second.lastUse <= completed_) it = erase(it);
            else (it++)->second.retired = true;
        }
    }

    /// Call after draining the old queue and before destroying its device.
    void resetDevice(Size next) {
        if (next <= device_) return;
        complete(device_, frame_);
        for (auto& [key, e] : entries_) release(e);
        device_ = next;
        completed_ = frame_ = 0;
    }

private:
    bool canFree(Size deficit, bool gpuOnly) const {
        for (const auto& [key, e] : entries_) {
            if (e.lastUse > completed_) continue;
            const auto bytes = gpuOnly ? e.gpu : e.charge;
            if (bytes >= deficit) return true;
            deficit -= bytes;
        }
        return false;
    }

    auto oldest(bool gpuOnly, const Entry* protectedEntry) {
        auto victim = entries_.end();
        for (auto it = entries_.begin(); it != entries_.end(); ++it) {
            const auto& e = it->second;
            if (&e == protectedEntry || e.lastUse > completed_ || (gpuOnly && !e.buffer)) continue;
            if (victim == entries_.end() || e.recent < victim->second.recent) victim = it;
        }
        return victim;
    }

    void release(Entry& e) {
        e.buffer.reset();
        gpu_ -= e.gpu;
        staging_ -= e.staging;
        e.gpu = e.staging = e.uploaded = e.lastUse = 0;
    }

    auto erase(typename Entries::iterator it) {
        release(it->second);
        cpu_ -= it->second.charge;
        return entries_.erase(it);
    }

    Entries entries_;
    TileLimits limits_;
    Size stagingLimit_, uploadLimit_;
    Size cpu_{}, gpu_{}, staging_{}, uploaded_{}, device_{}, frame_{}, completed_{}, clock_{};
};
}
