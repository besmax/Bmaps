/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "label_layout.hpp"

#include <algorithm>
#include <tuple>

namespace mir::mvt {
namespace {
auto identity(const Label& label) {
    const auto& b = label.box;
    return std::tuple(label.id, label.copy, label.source, b.left, b.top, b.right, b.bottom);
}

bool overlaps(SymbolBox a, SymbolBox b) {
    return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
}

int cell(double coordinate) {
    return static_cast<int>(std::floor(coordinate / 64));
}
}

bool Label::operator==(const Label& other) const {
    return priority == other.priority && identity(*this) == identity(other);
}

std::optional<std::vector<Label>> LabelLayout::place(std::span<const Label> labels, SymbolBox view,
                                                      LabelLimits limits) {
    if (!view.valid() || labels.size() > limits.candidates ||
        view.left < -1e8 || view.top < -1e8 || view.right > 1e8 || view.bottom > 1e8) return {};
    struct Candidate { Label label; int continuity; };
    std::vector<Candidate> ranked;
    for (const auto& label : labels) {
        if (!label.box.valid()) return {};
        if (!overlaps(view, label.box)) continue;
        const auto old = previous_.find({label.id, label.copy});
        const int continuity = old == previous_.end() ? int(older_.contains({label.id, label.copy}))
                                                       : old->second == label.source ? 3 : 2;
        ranked.push_back({label, continuity});
    }
    std::sort(ranked.begin(), ranked.end(), [](const Candidate& a, const Candidate& b) {
        if (a.label.priority != b.label.priority) return a.label.priority > b.label.priority;
        if (a.continuity != b.continuity) return a.continuity > b.continuity;
        return identity(a.label) < identity(b.label);
    });

    std::map<Key, std::uint64_t> selected;
    std::vector<Label> result;
    std::map<std::pair<int, int>, std::vector<std::size_t>> grid;
    for (const auto& candidate : ranked) {
        const auto& label = candidate.label;
        const Key key{label.id, label.copy};
        if (selected.contains(key)) continue;
        const auto box = label.box;
        const int x0 = cell(std::max(box.left, view.left)), x1 = cell(std::min(box.right, view.right));
        const int y0 = cell(std::max(box.top, view.top)), y1 = cell(std::min(box.bottom, view.bottom));
        bool blocked = false;
        for (int y = y0; !blocked && y <= y1; ++y) {
            for (int x = x0; !blocked && x <= x1; ++x) {
                if (!limits.work) return {};
                --limits.work;
                auto it = grid.find({x, y});
                if (it == grid.end()) continue;
                for (auto index : it->second) {
                    if (!limits.work) return {};
                    --limits.work;
                    if (overlaps(box, result[index].box)) {
                        blocked = true;
                        break;
                    }
                }
            }
        }
        if (blocked) continue;
        for (int y = y0; y <= y1; ++y)
            for (int x = x0; x <= x1; ++x) grid[{x, y}].push_back(result.size());
        selected.emplace(key, label.source);
        result.push_back(label);
    }
    older_ = std::move(previous_);
    previous_ = std::move(selected);
    return result;
}
}
