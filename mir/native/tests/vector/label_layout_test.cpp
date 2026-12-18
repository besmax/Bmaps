/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/label_layout.hpp"

#include <algorithm>
#include <cassert>
#include <cmath>

using namespace mir;
using namespace mir::mvt;

int main() {
    LabelLayout gap;
    const SymbolBox screen{0, 0, 500, 500};
    const Label copies[]{{1, 0, 9, 1, {10, 10, 20, 20}}, {1, 0, 1, 1, {11, 10, 21, 20}}};
    assert(gap.place(std::span(copies).first(1), screen)->at(0).source == 9);
    assert(gap.place({}, screen)->empty());
    assert(gap.place(copies, screen)->at(0).source == 9);
    LabelLayout layout;
    const SymbolBox view{0, 0, 512, 512};
    std::vector<Label> labels{
        {1, 0, 3, 10, {237, 80, 275, 100}},
        {1, 0, 4, 10, {238, 80, 276, 100}},
        {2, 0, 4, 10, {259, 84, 300, 103}},
        {3, 0, 5, 5, {275, 80, 305, 100}},
        {1, 1, 5, 10, {470, 80, 508, 100}},
        {9, 0, 1, 99, {-200, -50, -150, -10}},
    };
    const auto first = layout.place(labels, view);
    assert(first && first->size() == 3);
    assert(first->at(0).id == 1 && first->at(0).source == 3);
    assert(first->at(1).copy == 1 && first->at(2).id == 3);
    std::reverse(labels.begin(), labels.end());
    LabelLayout replay;
    assert(replay.place(labels, view) == first);
    for (int i = 1; i <= 100; ++i) {
        for (auto& item : labels) {
            item.box.left -= 0.125;
            item.box.right -= 0.125;
        }
        auto frame = layout.place(labels, view);
        assert(frame && frame->size() == 3 && frame->at(0).id == 1);
        assert(frame->at(0).box.left == 237 - i * 0.125);
    }
    const Label newcomer{0, 0, 3, 10, {230, 82, 260, 100}};
    labels.push_back(newcomer);
    assert(layout.place(labels, view)->at(0).id == 1);
    assert(layout.place({}, view)->empty());
    assert(layout.place(labels, view)->at(0).id == 1);
    layout.reset();
    assert(layout.place(labels, view)->at(0).id == 0);
    labels.back().priority++;
    assert(layout.place(labels, view)->at(0).id == 0);
    labels.back().priority--;
    assert(!layout.place(labels, view, {1, 100}));
    assert(!layout.place(labels, view, {100, 1}));
    assert(layout.place(labels, view)->at(0).id == 0);
    labels.back().box.left = NAN;
    assert(!layout.place(labels, view));
    assert(layout.place({}, view)->empty());
}
