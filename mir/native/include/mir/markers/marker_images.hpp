/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <algorithm>
#include <compare>
#include <cstddef>
#include <cstdint>
#include <map>
#include <optional>
#include <span>
#include <vector>

namespace mir {

struct MarkerImageKey {
    std::uint64_t id{}, revision{};
    int width{}, height{};
    auto operator<=>(const MarkerImageKey&) const = default;
};

struct MarkerImageRequest {
    MarkerImageKey key;
    int priority{};
};

struct MarkerImageLimits {
    std::size_t decodedBytes, decodedSlots, gpuBytes, gpuSlots;
    std::size_t pendingJobs, uploadsPerFrame, uploadBytesPerFrame;
};

struct MarkerImageUsage {
    // Includes reservations for outstanding jobs, even during cancellation.
    std::size_t decodedBytes{}, decodedSlots{}, gpuBytes{}, gpuSlots{}, pendingJobs{};
};

struct MarkerImageJob {
    MarkerImageKey key;
    std::uint64_t generation, id;
    bool operator==(const MarkerImageJob&) const = default;
};

struct MarkerImageSlot {
    std::uint64_t generation, id;
    auto operator<=>(const MarkerImageSlot&) const = default;
};

struct MarkerImageFrame {
    // One entry per request in draw order. Draw a placeholder for nullopt.
    std::vector<std::optional<MarkerImageSlot>> slots;
    std::vector<MarkerImageJob> jobs;
    std::size_t uploads{}, uploadBytes{};
    bool reusedBindings{};
};

/// Owner-thread GPU callbacks. The backend owns each successful upload until destroy.
struct MarkerImageBackend {
    virtual ~MarkerImageBackend() = default;
    /// Copy tightly packed top-down RGBA8 before returning. Failure leaves no allocation.
    virtual bool upload(MarkerImageSlot, MarkerImageKey, std::span<const std::uint8_t>) = 0;
    virtual void destroy(MarkerImageSlot) = 0;
};

/// One owner thread. Drain outstanding jobs and GPU submissions and detach
/// before destroying the cache. Backend callbacks must not reenter it.
class MarkerImages {
    using Serial = std::uint64_t;
    using Key = MarkerImageKey;
    using Slot = MarkerImageSlot;

    struct Work {
        MarkerImageJob job;
        std::size_t bytes;
        bool cancelled{};
        std::vector<std::uint8_t> pixels{};
    };

    struct Texture {
        Key key;
        std::size_t bytes;
        Serial lastUse;
        bool retired{};
    };

    struct Timeline {
        Serial submitted{}, completed{};
        std::size_t textures{};
    };

    struct Candidate {
        Key key;
        int priority;
        std::size_t bytes;
        std::size_t order;
        std::optional<Slot> slot{};
        Work* work{};
        bool selected{};
    };

    using Visible = std::map<Key, Candidate>;
    using Textures = std::map<Slot, Texture>;
    using Queue = std::map<Serial, Work>;

public:
    MarkerImages(MarkerImageLimits limits, MarkerImageBackend& backend)
        : limits_(limits), backend_(backend) {}
    MarkerImages(const MarkerImages&) = delete;
    MarkerImages& operator=(const MarkerImages&) = delete;

    [[nodiscard]] MarkerImageUsage usage() const { return usage_; }

    [[nodiscard]] bool attach(Serial generation) {
        if (generation <= generation_) return false;
        if (attached_) retireGeneration();
        generation_ = generation;
        attached_ = true;
        timelines_.try_emplace(generation);
        return true;
    }

    [[nodiscard]] bool detach(Serial generation) {
        if (!attached_ || generation != generation_) return false;
        retireGeneration();
        attached_ = false;
        return true;
    }

    /// Pass the complete visible set, with one current revision per image ID.
    /// Reserve a unique increasing GPU submission serial even for upload-only work.
    [[nodiscard]] std::optional<MarkerImageFrame> frame(
        Serial generation, Serial serial, std::span<const MarkerImageRequest> requests
    ) {
        if (!attached_ || generation != generation_) return std::nullopt;
        auto& timeline = timelines_.at(generation);
        if (serial <= timeline.submitted) return std::nullopt;

        if (matchesBindings(requests)) {
            MarkerImageFrame frame;
            frame.slots.reserve(requests.size());
            for (const auto& binding : bindings_) {
                binding.texture->second.lastUse = serial;
                frame.slots.insert(frame.slots.end(), binding.count, binding.texture->first);
            }
            timeline.submitted = serial;
            frame.reusedBindings = true;
            return frame;
        }
        bindings_.clear();
        Visible visible;
        std::map<Serial, Serial> revisions;
        for (const auto& request : requests) {
            const auto key = request.key;
            auto [revision, inserted] = revisions.emplace(key.id, key.revision);
            if (!inserted && revision->second != key.revision) return std::nullopt;
            const auto bytes = imageBytes(key);
            if (!bytes) continue;
            auto [it, added] = visible.try_emplace(key, Candidate{key, request.priority, bytes, visible.size()});
            if (!added) it->second.priority = std::max(it->second.priority, request.priority);
        }

        timeline.submitted = serial;
        matchTextures(visible, revisions);
        matchWork(visible);
        const auto ranked = select(visible);
        for (auto& [key, item] : visible) {
            if (!item.selected && item.work) {
                cancel(work_.find(item.work->job.id));
                item.work = nullptr;
            }
        }
        MarkerImageFrame result;
        upload(ranked, visible, serial, result);
        schedule(ranked, result);
        result.slots.reserve(requests.size());
        bool cacheable = work_.empty();
        if (cacheable) bindings_.reserve(std::min(requests.size(), limits_.gpuSlots));
        for (const auto& request : requests) {
            auto it = visible.find(request.key);
            auto slot = it == visible.end() ? std::nullopt : it->second.slot;
            if (slot) {
                auto texture = textures_.find(*slot);
                texture->second.lastUse = serial;
                if (cacheable) {
                    if (!bindings_.empty() && bindings_.back().texture == texture) ++bindings_.back().count;
                    else if (bindings_.size() < limits_.gpuSlots) bindings_.push_back({texture, 1});
                    else cacheable = false;
                }
            } else cacheable = false;
            result.slots.push_back(slot);
        }
        if (!cacheable) bindings_.clear();
        return result;
    }

    /// Deliver exactly one callback per job, including an empty span on failure or cancellation.
    [[nodiscard]] bool decoded(MarkerImageJob job, std::span<const std::uint8_t> rgba) {
        auto it = work_.find(job.id);
        if (it == work_.end() || it->second.job != job || !it->second.pixels.empty()) return false;
        auto& item = it->second;
        if (item.cancelled || rgba.size() != item.bytes) {
            releaseWork(it);
            return false;
        }
        item.pixels.assign(rgba.begin(), rgba.end());
        --usage_.pendingJobs;
        return true;
    }

    /// Only the GPU fence for all submissions through serial may advance this watermark.
    [[nodiscard]] bool complete(Serial generation, Serial serial) {
        auto it = timelines_.find(generation);
        if (it == timelines_.end() || serial <= it->second.completed || serial > it->second.submitted)
            return false;
        it->second.completed = serial;
        collect(generation);
        return true;
    }

private:
    std::size_t imageBytes(Key key) const {
        if (key.width <= 0 || key.height <= 0) return 0;
        const auto limit = std::min({limits_.decodedBytes, limits_.gpuBytes, limits_.uploadBytesPerFrame});
        if (std::size_t(key.width) > limit / 4 / key.height) return 0;
        return std::size_t(key.width) * key.height * 4;
    }

    void retireGeneration() {
        bindings_.clear();
        for (auto& [slot, texture] : textures_) texture.retired = true;
        for (auto it = work_.begin(); it != work_.end();) cancel(it++);
        collect(generation_);
        if (!timelines_.at(generation_).textures) timelines_.erase(generation_);
    }

    void collect(Serial generation) {
        auto& timeline = timelines_.at(generation);
        for (auto it = textures_.begin(); it != textures_.end();) {
            auto current = it++;
            if (current->first.generation == generation && current->second.retired &&
                current->second.lastUse <= timeline.completed) {
                destroy(current);
            }
        }
        if ((!attached_ || generation != generation_) && !timeline.textures) timelines_.erase(generation);
    }

    void destroy(Textures::iterator it) {
        backend_.destroy(it->first);
        --timelines_.at(it->first.generation).textures;
        usage_.gpuBytes -= it->second.bytes;
        --usage_.gpuSlots;
        textures_.erase(it);
    }

    void releaseWork(Queue::iterator it) {
        if (it->second.pixels.empty()) --usage_.pendingJobs;
        usage_.decodedBytes -= it->second.bytes;
        --usage_.decodedSlots;
        work_.erase(it);
    }

    void cancel(Queue::iterator it) {
        if (it->second.pixels.empty()) it->second.cancelled = true;
        else releaseWork(it);
    }

    void matchTextures(Visible& visible, const std::map<Serial, Serial>& revisions) {
        for (auto& [slot, texture] : textures_) {
            if (texture.retired) continue;
            auto revision = revisions.find(texture.key.id);
            if (revision != revisions.end() && revision->second != texture.key.revision) {
                texture.retired = true;
            } else if (auto it = visible.find(texture.key); it != visible.end()) {
                it->second.slot = slot;
            }
        }
        collect(generation_);
    }

    void matchWork(Visible& visible) {
        for (auto it = work_.begin(); it != work_.end();) {
            auto current = it++;
            auto& item = current->second;
            if (item.cancelled) continue;
            auto candidate = visible.find(item.job.key);
            if (candidate == visible.end()) cancel(current);
            else candidate->second.work = &item;
        }
    }

    // Protect visible residents before admitting equal-priority misses, regardless of draw order.
    std::vector<Candidate*> select(Visible& visible) const {
        std::vector<Candidate*> ranked;
        ranked.reserve(visible.size());
        for (auto& [key, candidate] : visible) ranked.push_back(&candidate);
        std::sort(ranked.begin(), ranked.end(), [](const Candidate* a, const Candidate* b) {
            if (a->priority != b->priority) return a->priority > b->priority;
            if (bool(a->slot) != bool(b->slot)) return bool(a->slot);
            if (bool(a->work) != bool(b->work)) return bool(a->work);
            return a->order < b->order;
        });
        auto remaining = limits_.gpuBytes;
        std::size_t count = 0;
        for (auto* item : ranked) {
            if (count < limits_.gpuSlots && item->bytes <= remaining) {
                remaining -= item->bytes;
                item->selected = true;
                ranked[count++] = item;
            }
        }
        ranked.resize(count);
        return ranked;
    }

    struct Victim {
        Textures::iterator texture;
        Candidate* visible;
        bool pinned;
    };

    std::vector<Victim> victims(Visible& visible) {
        std::vector<Victim> result;
        const auto completed = timelines_.at(generation_).completed;
        for (auto it = textures_.begin(); it != textures_.end(); ++it) {
            if (it->second.retired) continue;
            const bool pinned = it->second.lastUse > completed;
            auto match = visible.find(it->second.key);
            if (match == visible.end()) result.push_back({it, nullptr, pinned});
            else if (!match->second.selected) result.push_back({it, &match->second, pinned});
        }
        // Take offscreen LRU entries from the back before displacing lower priorities.
        std::sort(result.begin(), result.end(), [](const Victim& a, const Victim& b) {
            if (a.pinned != b.pinned) return a.pinned;
            if (bool(a.visible) != bool(b.visible)) return bool(a.visible);
            if (a.visible && a.visible->priority != b.visible->priority)
                return a.visible->priority > b.visible->priority;
            return a.texture->second.lastUse > b.texture->second.lastUse;
        });
        return result;
    }

    bool makeRoom(std::size_t bytes, std::vector<Victim>& available) {
        std::size_t free = limits_.gpuBytes - usage_.gpuBytes;
        std::size_t count = 0;
        bool pinned = false;
        const auto needsRoom = [&] {
            return free < bytes || (!count && usage_.gpuSlots == limits_.gpuSlots);
        };
        while (needsRoom() && count < available.size()) {
            const auto& victim = available[available.size() - count - 1];
            free += victim.texture->second.bytes;
            pinned |= victim.pinned;
            ++count;
        }
        if (pinned) {
            // Redrawing any required fallback can keep the victims pinned in alternating frames.
            for (const auto& victim : std::span(available).last(count)) {
                if (victim.visible) victim.visible->slot.reset();
            }
            return false;
        }
        if (needsRoom()) return false;
        while (count > 0) {
            auto victim = available.back();
            available.pop_back();
            if (victim.visible) victim.visible->slot.reset();
            destroy(victim.texture);
            --count;
        }
        return true;
    }

    void upload(const std::vector<Candidate*>& ranked, Visible& visible,
                Serial serial, MarkerImageFrame& result) {
        std::optional<std::vector<Victim>> available;
        auto attempts = limits_.uploadsPerFrame;
        auto bytes = limits_.uploadBytesPerFrame;
        for (auto* item : ranked) {
            if (!attempts || nextSlot_ == 0) break;
            if (!item->work || item->work->pixels.empty() || item->bytes > bytes) continue;
            if (!available) available = victims(visible);
            if (!makeRoom(item->bytes, *available)) continue;
            --attempts;
            bytes -= item->bytes;
            Slot slot{generation_, nextSlot_++};
            if (!backend_.upload(slot, item->key, item->work->pixels)) continue;
            textures_.emplace(slot, Texture{item->key, item->bytes, serial});
            ++timelines_.at(generation_).textures;
            ++usage_.gpuSlots;
            usage_.gpuBytes += item->bytes;
            ++result.uploads;
            result.uploadBytes += item->bytes;
            item->slot = slot;
            releaseWork(work_.find(item->work->job.id));
            item->work = nullptr;
        }
    }

    void schedule(const std::vector<Candidate*>& ranked, MarkerImageFrame& result) {
        if (!limits_.uploadsPerFrame) return;
        for (auto* item : ranked) {
            if (item->slot || item->work) continue;
            if (usage_.pendingJobs == limits_.pendingJobs ||
                usage_.decodedSlots == limits_.decodedSlots || nextJob_ == 0) break;
            if (item->bytes > limits_.decodedBytes - usage_.decodedBytes) continue;
            MarkerImageJob job{item->key, generation_, nextJob_++};
            work_.emplace(job.id, Work{job, item->bytes});
            ++usage_.pendingJobs;
            ++usage_.decodedSlots;
            usage_.decodedBytes += item->bytes;
            result.jobs.push_back(job);
        }
    }

    MarkerImageLimits limits_;
    MarkerImageBackend& backend_;
    MarkerImageUsage usage_;
    Serial generation_{}, nextJob_{1}, nextSlot_{1};
    bool attached_{};
    std::map<Serial, Timeline> timelines_;
    Textures textures_;
    // Current, fully resident draw list only. Clear before retiring or replacing any of its slots.
    struct Binding {
        Textures::iterator texture;
        std::size_t count;
    };

    bool matchesBindings(std::span<const MarkerImageRequest> requests) const {
        if (bindings_.empty()) return false;
        for (const auto& binding : bindings_) {
            if (binding.count > requests.size()) return false;
            for (const auto& request : requests.first(binding.count)) {
                if (binding.texture->second.key != request.key) return false;
            }
            requests = requests.subspan(binding.count);
        }
        return requests.empty();
    }

    std::vector<Binding> bindings_;
    Queue work_;
};

} // namespace mir
