/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/mvt_style.hpp"

#include <cassert>
#include <cmath>

using namespace mir::mvt;

int main() {
    Layer roads;
    roads.name = "roads";
    roads.extent = 4096;
    roads.keys = {"class"};
    roads.values = {std::string("primary"), std::string("minor")};
    Feature road;
    road.kind = Kind::line;
    road.tags = {0, 0};
    roads.features.push_back(road);
    road.tags = {0, 1};
    roads.features.push_back(road);
    StyleRule outline;
    outline.id = "outline";
    outline.type = "line";
    outline.sourceLayer = "roads";
    outline.color = 0xff302010;
    outline.minZoom = 3;
    outline.maxZoom = 8;
    outline.filter = {"==", "class", std::string("primary")};
    outline.widthStops = {{4, 2}, {6, 6}};
    auto inside = outline;
    inside.id = "inside";
    inside.filter = {"has", "class", {}};
    inside.widthStops.clear();
    inside.width = 1;
    std::vector<StyleRule> rules{outline, inside};
    const auto run = [&](double zoom) { return evaluate(roads, rules, zoom, 50); };
    assert(run(2.999).draws.empty() && run(8).draws.empty());
    assert(run(3).draws.at(0).draw.strokePixels == 2);
    assert(run(7.99).draws.at(0).draw.strokePixels == 6);
    auto result = run(4.5);
    assert(result.error == StyleError::none && result.draws.size() == 3);
    assert(result.draws[0].draw.feature == &roads.features[0]);
    assert(result.draws[0].draw.strokePixels == 3 && result.draws[0].color == 0xff302010);
    assert(result.draws[1].draw.strokePixels == 1 && result.draws[2].draw.feature == &roads.features[1]);
    assert(result.draws[0].draw.id != result.draws[1].draw.id);
    assert(evaluate(roads, rules, 5, 1).error == StyleError::limit);
    rules[1].color = 0x00112233;
    rules[0].color = 0x80112233;
    const auto alpha = run(5);
    assert(alpha.draws.size() == 1 && alpha.draws[0].draw.strokeAlpha == 128. / 255.);
    rules[0].widthStops = {{-1e308, 1}, {1e308, 4}};
    assert(run(5).error == StyleError::invalid);
    rules = {outline, inside};
    rules[1].filter.op = "unknown";
    assert(run(4).error == StyleError::unsupported && run(4).rule == 1 && run(4).draws.empty());
    rules[1] = inside;
    rules[0].widthStops[1].zoom = 4;
    assert(run(4).error == StyleError::invalid);
    rules = {outline};
    rules[0].filter.key = "missing";
    assert(run(5).draws.empty());
    rules[0].sourceLayer = "land";
    rules[0].filter = {};
    assert(run(5).draws.empty());
    rules[0].type = "symbol";
    assert(run(5).error == StyleError::unsupported);
    assert(run(NAN).error == StyleError::invalid);
    rules = {outline};
    rules[0].filter.expected = std::int64_t(7);
    roads.values[0] = std::uint64_t(7);
    assert(run(5).draws.size() == 1);
    roads.values[0] = 7.0;
    assert(run(5).draws.size() == 1);
    roads.values[0] = true;
    assert(run(5).draws.empty());
    roads.values[0] = UINT64_MAX;
    rules[0].filter.expected = -std::int64_t(1);
    assert(run(5).draws.empty());
    assert(evaluate(roads, rules, 5, 50, 1, 0).error == StyleError::limit);
    roads.features[0].kind = Kind::polygon;
    rules[0] = inside;
    rules[0].type = "fill";
    rules[0].opacity = 0.6;
    const auto fill = run(5);
    assert(fill.draws.size() == 1 && fill.draws[0].draw.fillAlpha == 0.6);
}
