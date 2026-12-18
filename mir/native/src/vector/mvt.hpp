/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/raster/tile_decode.hpp>

#include <string>
#include <variant>

namespace mir::mvt {

enum class Kind { point = 1, line, polygon };

struct Point {
    std::int32_t x, y;
    bool operator==(const Point&) const = default;
};

using Value = std::variant<std::string, float, double, std::int64_t, std::uint64_t, bool>;

struct Feature {
    std::optional<std::uint64_t> id;
    Kind kind{};
    std::vector<std::uint32_t> tags;
    std::vector<Point> points;
    std::vector<std::size_t> starts;
};

struct Layer {
    std::string name;
    std::uint32_t extent{};
    std::vector<std::string> keys;
    std::vector<Value> values;
    std::vector<Feature> features;
};

struct Result {
    TileStatus status{};
    std::vector<Layer> layers;
    std::size_t chargedBytes{};
};

/// Decode one uncompressed MVT 2.x payload. Coordinates retain the layer's
/// tile-local extent and buffer. On failure no partial layers escape.
Result decode(std::span<const std::uint8_t> bytes, TileDecodeLimits limits = {});

}
