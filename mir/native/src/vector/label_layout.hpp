/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/placed_symbol.hpp>

#include <map>
#include <optional>
#include <span>
#include <vector>

namespace mir::mvt {

struct Label {
    std::uint64_t id;
    std::int64_t copy;
    std::uint64_t source;
    int priority;
    SymbolBox box;

    bool operator==(const Label& other) const;
};

struct LabelLimits {
    std::size_t candidates{100000}, work{1000000};
};

/// One layout per viewport. Supply fresh screen boxes for every tile in
/// this frame. Stable label IDs span source tiles and levels within a world copy.
class LabelLayout {
public:
    void reset() { previous_.clear(); gap_ = false; }
    std::optional<std::vector<Label>> place(std::span<const Label> labels, SymbolBox view,
                                            LabelLimits limits = {});
private:
    using Key = std::pair<std::uint64_t, std::int64_t>;
    std::map<Key, std::uint64_t> previous_;
    bool gap_{};
};
}
