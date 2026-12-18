/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt_mesh.hpp"

namespace mir::mvt {

struct Filter {
    std::string op, key;
    Value expected{};
};

struct WidthStop {
    double zoom, width;
};

struct StyleRule {
    std::string id, type, sourceLayer;
    double minZoom{}, maxZoom{24};
    Filter filter{};
    std::uint32_t color{0xff000000};
    double opacity{1}, width{1};
    std::vector<WidthStop> widthStops;
};

enum class StyleError { none, unsupported, invalid, limit };

struct StyledDraw {
    Draw draw;
    std::uint32_t color;
    std::size_t rule;
};

struct StyleResult {
    StyleError error{};
    std::size_t rule{};
    std::vector<StyledDraw> draws;
};

/// The input layer must outlive the returned draws. Merge by rule index across
/// sources and assign non-overlapping picking ID ranges per frame.
StyleResult evaluate(const Layer& layer, std::span<const StyleRule> rules, double zoom,
                     std::size_t drawLimit, SymbolId firstId = 1, std::size_t workLimit = 1u << 20);
}
