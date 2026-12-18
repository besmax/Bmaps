/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/marker_clip.hpp>
#include <mir/markers/marker_images.hpp>

#include <array>
#include <numbers>
#include <vector>

namespace mir {

struct StackPhoto {
    SymbolId id;
    SymbolArtwork artwork;
};

struct PhotoTexture {
    MarkerImageSlot slot;
    AtlasRegion region;
};

struct PlacedPhoto {
    SymbolId id;
    bool placeholder;
    std::optional<MarkerImageSlot> texture;
    PlacedSymbol placed;
    MarkerClip clip;
};

struct PhotoStackFrame {
    std::vector<PlacedPhoto> items;
    std::optional<SymbolBox> bounds;

    [[nodiscard]] std::optional<SymbolId> pick(LocalPoint screen) const {
        for (auto it = items.rbegin(); it != items.rend(); ++it) {
            if (it->clip.hit(it->placed, screen)) return it->id;
        }
        return {};
    }
};

/// Maintains selection and animated placement for the first eight photos in back-to-front
/// source order. Sample one displayed layout for both rendering and hit testing.
class PhotoStack {
public:
    static constexpr std::size_t maxVisible = 8;

    /// Source order is back to front. Only the visible prefix owns layout state.
    [[nodiscard]] bool update(std::span<const StackPhoto> photos, bool expanded,
                              std::int64_t now, std::int64_t duration) {
        if (now < lastUpdate_ || duration < 0) return false;
        const auto count = std::min(photos.size(), maxVisible);
        std::vector<Entry> next;
        next.reserve(count);
        for (std::size_t i = 0; i < count; ++i) {
            const auto photo = photos[i];
            if (find(next, photo.id) != next.end()) return false;
            const auto target = layout(i, count, expanded);
            auto previous = find(entries_, photo.id);
            Entry entry{photo, layout(i, count, false), target, now, duration};
            if (previous != entries_.end()) {
                if (previous->to == target && duration > 0) {
                    entry = *previous;
                    entry.photo = photo;
                } else {
                    entry.from = previous->pose(now);
                }
            }
            next.push_back(entry);
        }
        if (selected_ && find(next, *selected_) == next.end()) {
            const auto hidden = photos.subspan(count);
            if (std::none_of(hidden.begin(), hidden.end(),
                    [&](StackPhoto photo) { return photo.id == *selected_; })) {
                selected_.reset();
            }
        }
        entries_.swap(next);
        lastUpdate_ = now;
        return true;
    }

    [[nodiscard]] bool select(SymbolId id) {
        if (find(entries_, id) == entries_.end()) return false;
        selected_ = id;
        return true;
    }

    [[nodiscard]] std::optional<SymbolId> selected() const { return selected_; }

    // Resolve through the shared image cache by artwork, revision and pixel size.
    // Pending entries draw the same local mask with placeholder artwork.
    template<class Resolve>
    [[nodiscard]] std::optional<PhotoStackFrame> sample(const PlacedSymbol& parent,
            std::int64_t now, int pixels, Resolve&& resolve) const {
        if (now < lastUpdate_ || pixels <= 0) return {};
        PhotoStackFrame frame;
        const float half = float((slot.right - slot.left) / 2);
        if (!markerExtentVisible(half, float(parent.symbol.pose.scale)) || !markerOpacity(parent.symbol))
            return frame;
        frame.items.reserve(entries_.size());
        using Lookup = std::pair<SymbolArtwork, std::optional<PhotoTexture>>;
        std::array<Lookup, maxVisible> images{};
        auto end = images.begin();
        for (const auto& entry : entries_) {
            auto image = std::find_if(images.begin(), end, [&](const Lookup& value) {
                return value.first == entry.photo.artwork;
            });
            if (image == end) {
                *image = {entry.photo.artwork, resolve(entry.photo.artwork, pixels)};
                ++end;
            }
            const auto& binding = image->second;
            auto clip = MarkerClip::make(slot, MarkerMask::Circle, 0, MarkerAspect::Crop,
                                         binding ? binding->region : AtlasRegion{0, 0, 1, 1, 1, 1});
            if (!clip) return {};
            auto placed = place(parent, entry.photo, entry.pose(now));
            if (!extend(frame.bounds, placed)) return {};
            const auto texture = binding ? std::optional{binding->slot} : std::nullopt;
            frame.items.push_back({entry.photo.id, !texture, texture, placed, *clip});
        }
        return frame;
    }

private:
    struct Pose {
        double x, y, degrees;
        bool operator==(const Pose&) const = default;
    };

    struct Entry {
        StackPhoto photo;
        Pose from, to;
        std::int64_t start, duration;

        [[nodiscard]] Pose pose(std::int64_t now) const {
            const auto elapsed = now - start;
            if (elapsed >= duration) return to;
            const double t = static_cast<double>(elapsed) / static_cast<double>(duration);
            return {std::lerp(from.x, to.x, t), std::lerp(from.y, to.y, t),
                    std::lerp(from.degrees, to.degrees, t)};
        }
    };

    static std::vector<Entry>::const_iterator find(const std::vector<Entry>& entries, SymbolId id) {
        return std::find_if(entries.begin(), entries.end(),
                            [id](const Entry& entry) { return entry.photo.id == id; });
    }

    static Pose layout(std::size_t index, std::size_t count, bool expanded) {
        if (count == 1) return {};
        const double rank = 2. * index / (count - 1) - 1.;
        if (!expanded) return {4 * rank, -2 * rank, 8 * rank};
        const double angle = rank * std::numbers::pi / 3;
        const double radius = 20. * count;
        return {radius * std::sin(angle), -radius * std::cos(angle), 15 * rank};
    }

    static PlacedSymbol place(const PlacedSymbol& parent, StackPhoto photo, Pose pose) {
        const double angle = pose.degrees * std::numbers::pi / 180;
        const double c = std::cos(angle), s = std::sin(angle);
        PlacedSymbol placed{parent.symbol, slot, parent.project({pose.x, pose.y}),
                            parent.cosine * c - parent.sine * s, parent.sine * c + parent.cosine * s};
        placed.symbol.pose.rotationDegrees += pose.degrees;
        placed.symbol.artwork = photo.artwork;
        return placed;
    }

    static bool extend(std::optional<SymbolBox>& bounds, const PlacedSymbol& placed) {
        for (auto x : {slot.left, slot.right}) {
            for (auto y : {slot.top, slot.bottom}) {
                const auto p = placed.project({x, y});
                if (!std::isfinite(p.x) || !std::isfinite(p.y)) return false;
                if (!bounds) bounds = SymbolBox{p.x, p.y, p.x, p.y};
                bounds->left = std::min(bounds->left, p.x);
                bounds->top = std::min(bounds->top, p.y);
                bounds->right = std::max(bounds->right, p.x);
                bounds->bottom = std::max(bounds->bottom, p.y);
            }
        }
        return true;
    }

    static constexpr SymbolBox slot{-20, -20, 20, 20};
    std::vector<Entry> entries_;
    std::int64_t lastUpdate_{};
    std::optional<SymbolId> selected_;
};

} // namespace mir
