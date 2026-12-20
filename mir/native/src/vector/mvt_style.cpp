/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "mvt_style.hpp"

#include <string_view>
#include <utility>

namespace mir::mvt {
namespace {
StyleError validate(const StyleRule& rule) {
    const auto& op = rule.filter.op;
    if ((rule.type != "line" && rule.type != "fill") ||
        (!op.empty() && op != "==" && op != "has")) return StyleError::unsupported;
    if (rule.id.empty() || rule.sourceLayer.empty() || (!op.empty() && rule.filter.key.empty()) ||
        !(rule.minZoom >= 0 && rule.minZoom < rule.maxZoom && rule.maxZoom <= 24) ||
        !(rule.opacity >= 0 && rule.opacity <= 1) || !std::isfinite(rule.width) ||
        rule.width < 0 || rule.widthStops.size() == 1) return StyleError::invalid;
    if (rule.type == "fill" && !rule.widthStops.empty()) return StyleError::unsupported;
    double last = -INFINITY;
    for (auto stop : rule.widthStops) {
        if (!(stop.zoom >= 0 && stop.zoom <= 24) || stop.zoom <= last || !std::isfinite(stop.width) ||
            stop.width < 0) return StyleError::invalid;
        last = stop.zoom;
    }
    return StyleError::none;
}

double widthAt(const StyleRule& rule, double zoom) {
    const auto& stops = rule.widthStops;
    if (stops.empty()) return rule.width;
    if (zoom <= stops.front().zoom) return stops.front().width;
    for (std::size_t i = 1; i < stops.size(); ++i) {
        const auto a = stops[i - 1], b = stops[i];
        if (zoom <= b.zoom) return std::lerp(a.width, b.width, (zoom - a.zoom) / (b.zoom - a.zoom));
    }
    return stops.back().width;
}

template<class I>
bool equalInteger(I integer, double real) {
    constexpr double limit = std::is_signed_v<I> ? 0x1p63 : 0x1p64;
    const double lower = std::is_signed_v<I> ? -limit : 0;
    return real >= lower && real < limit && std::trunc(real) == real && static_cast<I>(real) == integer;
}

bool equalValue(const Value& lhs, const Value& rhs) {
    return std::visit([]<class A, class B>(const A& a, const B& b) {
        if constexpr (std::is_same_v<A, B>) return a == b;
        else if constexpr (!std::is_arithmetic_v<A> || !std::is_arithmetic_v<B> ||
                           std::is_same_v<A, bool> || std::is_same_v<B, bool>) return false;
        else if constexpr (std::is_integral_v<A> && std::is_integral_v<B>) return std::cmp_equal(a, b);
        else if constexpr (std::is_integral_v<A>) return equalInteger(a, b);
        else if constexpr (std::is_integral_v<B>) return equalInteger(b, a);
        else return a == b;
    }, lhs, rhs);
}

bool matches(const Layer& layer, const Feature& feature, const Filter& filter) {
    if (filter.op.empty()) return true;
    for (std::size_t i = 0; i + 1 < feature.tags.size(); i += 2) {
        const auto k = feature.tags[i], v = feature.tags[i + 1];
        if (k >= layer.keys.size() || v >= layer.values.size()) return false;
        if (layer.keys[k] == filter.key) return filter.op == "has" || equalValue(layer.values[v], filter.expected);
    }
    return false;
}
}

StyleResult evaluate(const Layer& layer, std::span<const StyleRule> rules, double zoom,
                     std::size_t drawLimit, SymbolId firstId, std::size_t workLimit) {
    if (!std::isfinite(zoom)) return {StyleError::invalid, 0, {}};
    std::set<std::string_view> names;
    StyleResult result;
    for (std::size_t i = 0; i < rules.size(); ++i) {
        const auto& rule = rules[i];
        if (rule.widthStops.size() >= workLimit) return {StyleError::limit, i, {}};
        workLimit -= rule.widthStops.size() + 1;
        const auto error = validate(rule);
        if (error != StyleError::none) return {error, i, {}};
        if (!names.insert(rule.id).second) return {StyleError::invalid, i, {}};
        if (layer.name != rule.sourceLayer || zoom < rule.minZoom || zoom >= rule.maxZoom) continue;
        const bool fill = rule.type == "fill";
        const double width = fill ? 0 : widthAt(rule, zoom);
        const double alpha = rule.opacity * ((rule.color >> 24) / 255.);
        if (alpha == 0 || (!fill && width == 0)) continue;
        for (const auto& feature : layer.features) {
            if (feature.tags.size() >= workLimit) return {StyleError::limit, i, {}};
            workLimit -= feature.tags.size() + 1;
            if (feature.kind == Kind::point || (fill && feature.kind != Kind::polygon) ||
                !matches(layer, feature, rule.filter)) continue;
            if (result.draws.size() >= drawLimit || result.draws.size() > UINT64_MAX - firstId)
                return {StyleError::limit, i, {}};
            Draw draw{&feature, firstId + result.draws.size(), fill ? alpha : 0, width, alpha};
            result.draws.push_back({draw, rule.color | 0xff000000u, i});
        }
    }
    return result;
}
}
