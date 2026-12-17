/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/camera/plane.hpp>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <map>
#include <optional>
#include <set>
#include <span>
#include <utility>

namespace mir {

using SymbolId = std::uint64_t;

struct SymbolPose {
    double scale{1}, rotationDegrees{}, alpha{1};
    bool operator==(const SymbolPose&) const = default;
};

struct SymbolArtwork {
    std::uint64_t id{}, revision{};
    bool operator==(const SymbolArtwork&) const = default;
};

struct Symbol {
    SymbolId id{};
    int z{};
    PlanePoint position;
    SymbolPose pose;
    SymbolArtwork artwork;
    bool operator==(const Symbol&) const = default;
};

/// Mutable symbol catalog keyed by stable ID. Iterate in ascending z and ID to draw back to front.
class SymbolStore {
public:
    [[nodiscard]] const Symbol* find(SymbolId id) const {
        const auto it = zById.find(id);
        if (it == zById.end()) return nullptr;
        return &ordered.at({it->second, id});
    }

    /// Visit in ascending z, then ascending ID. Keep the store fixed during traversal.
    template<class Visitor>
    void forEachOrdered(Visitor&& visit) const {
        for (const auto& [key, symbol] : ordered) visit(symbol);
    }

    /// Each ID may occur once per batch. Return the number of changed records,
    /// or nullopt for an invalid batch. Identical replacements count as zero.
    [[nodiscard]] std::optional<std::size_t> apply(std::span<const Symbol> inserted,
            std::span<const Symbol> updated, std::span<const SymbolId> removed) {
        std::set<SymbolId> touched;
        SymbolStore additions;
        for (const auto& value : inserted) {
            if (!valid(value) || zById.contains(value.id) || !touched.insert(value.id).second)
                return std::nullopt;
            additions.zById.emplace(value.id, value.z);
            additions.ordered.emplace(OrderKey{value.z, value.id}, value);
        }
        for (const auto& value : updated) {
            if (!valid(value) || !zById.contains(value.id) || !touched.insert(value.id).second)
                return std::nullopt;
        }
        for (SymbolId id : removed) {
            if (!zById.contains(id) || !touched.insert(id).second) return std::nullopt;
        }

        // All nodes needed for insertion exist before the first live edit.
        std::size_t changes = inserted.size() + removed.size();
        ordered.merge(additions.ordered);
        zById.merge(additions.zById);
        for (const auto& value : updated) {
            if (replace(value)) ++changes;
        }
        for (SymbolId id : removed) {
            const auto it = zById.find(id);
            ordered.erase({it->second, id});
            zById.erase(it);
        }
        return changes;
    }

private:
    friend class SymbolLayer;
    using OrderKey = std::pair<int, SymbolId>;
    std::map<OrderKey, Symbol> ordered;
    std::map<SymbolId, int> zById;

    static bool valid(const Symbol& value) {
        const auto fraction = [](double f) { return f >= 0 && f < 1; };
        return fraction(value.position.x.fraction) && fraction(value.position.y.fraction) &&
            std::isfinite(value.pose.scale) && value.pose.scale >= 0 &&
            std::isfinite(value.pose.rotationDegrees) &&
            value.pose.alpha >= 0 && value.pose.alpha <= 1;
    }

    bool replace(const Symbol& value) {
        int& z = zById.at(value.id);
        const auto it = ordered.find({z, value.id});
        if (it->second == value) return false;
        it->second = value;
        if (value.z != z) {
            auto node = ordered.extract(it);
            z = value.z;
            node.key().first = z;
            ordered.insert(std::move(node));
        }
        return true;
    }
};

} // namespace mir
