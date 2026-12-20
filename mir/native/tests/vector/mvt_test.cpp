/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/mvt.hpp"

#include <cassert>
#include <algorithm>

using namespace mir;
using namespace mir::mvt;
using Bytes = std::vector<std::uint8_t>;

namespace {
void message(Bytes& out, unsigned char key, const Bytes& body) {
    assert(body.size() < 128);
    out.insert(out.end(), {key, static_cast<unsigned char>(body.size())});
    out.insert(out.end(), body.begin(), body.end());
}

Bytes tile(unsigned char kind, Bytes commands, Bytes tags = {0, 0}) {
    Bytes feature{8, 42, 24, kind};
    message(feature, 18, tags);
    message(feature, 34, commands);
    Bytes layer{120, 2, 10, 1, 'a', 40, 128, 32};
    message(layer, 18, feature);
    message(layer, 26, {'k'});
    message(layer, 34, {10, 1, 'v'});
    Bytes result;
    message(result, 26, layer);
    return result;
}

std::size_t layerStringBudget(const Layer& layer) {
    return layer.name.capacity() + layer.keys[0].capacity() + std::get<std::string>(layer.values[0]).capacity() + 3;
}

void valid() {
    const auto decoded = decode(tile(1, {17, 6, 3, 1, 8}));
    assert(decoded.status == TileStatus::ok);
    assert(decoded.chargedBytes == sizeof(Layer) + sizeof(Feature) + sizeof(Value) + sizeof(std::string) +
           sizeof(std::size_t) + 2 * sizeof(Point) + 2 * sizeof(std::uint32_t) +
           layerStringBudget(decoded.layers[0]));
    const auto& layer = decoded.layers.at(0);
    assert(layer.name == "a" && layer.extent == 4096);
    const auto& feature = layer.features.at(0);
    assert(feature.id == 42 && feature.kind == Kind::point);
    assert(layer.keys.at(feature.tags.at(0)) == "k");
    assert(std::get<std::string>(layer.values.at(feature.tags.at(1))) == "v");
    assert((feature.points == std::vector<Point>{{3, -2}, {2, 2}}));
    const auto line = decode(tile(2, {9, 0, 0, 10, 4, 4, 9, 2, 0, 10, 4, 0}));
    assert(line.status == TileStatus::ok);
    const auto& lines = line.layers.at(0).features.at(0);
    assert(lines.starts.size() == 2 && lines.starts[1] == 2);
    assert((lines.points[2] == Point{3, 2}));
    assert(decode(tile(3, {9, 0, 0, 18, 8, 0, 0, 8, 15})).status == TileStatus::ok);
    assert(decode({}).status == TileStatus::ok);
}

void malformed() {
    const Bytes point{9, 0, 0};
    for (const Bytes& bytes : {Bytes{26, 127}, Bytes(11, 255), tile(1, {9, 0}),
             tile(1, {1}), tile(1, point, {0}), tile(1, point, {0, 1}),
             tile(2, point), tile(2, {9, 0, 0, 10, 0, 0}),
             tile(3, {9, 0, 0, 18, 8, 0, 0, 8}),
             tile(3, {9, 0, 0, 18, 0, 8, 8, 0, 15}),
             tile(1, {17, 254, 255, 255, 255, 15, 0, 2, 0})}) {
        assert(decode(bytes).status == TileStatus::corrupt);
    }
    auto bytes = tile(1, point);
    bytes.push_back(26);
    const auto result = decode(bytes);
    assert(result.status == TileStatus::corrupt && result.layers.empty());
}

void dictionaries() {
    Bytes layer{120, 2, 10, 1, 'a', 40, 16};
    for (const Bytes& field : {Bytes{21, 0, 0, 128, 63}, Bytes{25, 0, 0, 0, 0, 0, 0, 0, 64},
                               Bytes{32, 7}, Bytes{40, 8}, Bytes{48, 9}, Bytes{56, 1}}) {
        message(layer, 34, field);
    }
    Bytes bytes;
    message(bytes, 26, layer);
    const auto decoded = decode(bytes);
    const auto& values = decoded.layers.at(0).values;
    assert(std::get<float>(values.at(0)) == 1);
    assert(std::get<double>(values.at(1)) == 2);
    assert(std::get<std::int64_t>(values.at(2)) == 7);
    assert(std::get<std::uint64_t>(values.at(3)) == 8);
    assert(std::get<std::int64_t>(values.at(4)) == -5);
    assert(std::get<bool>(values.at(5)));
    message(bytes, 26, layer);
    assert(decode(bytes).status == TileStatus::corrupt);
    bytes.clear();
    layer[4] = 0xff;
    message(bytes, 26, layer);
    assert(decode(bytes).status == TileStatus::corrupt);
}

void rings() {
    const auto polygon = tile(3, {9, 0, 0, 26, 20, 0, 0, 20, 19, 0, 15,
                                  9, 4, 15, 18, 0, 4, 4, 0, 15});
    const auto decoded = decode(polygon);
    assert(decoded.status == TileStatus::ok);
    assert(decoded.layers.at(0).features.at(0).starts.at(1) == 4);
    for (std::size_t n = 1; n < polygon.size(); ++n) {
        assert(decode(std::span(polygon).first(n)).status == TileStatus::corrupt);
    }
}

void limits() {
    const auto bytes = tile(1, {9, 0, 0});
    TileDecodeLimits budget;
    budget.maxEncodedBytes = bytes.size();
    assert(decode(bytes, budget).status == TileStatus::ok);
    --budget.maxEncodedBytes;
    assert(decode(bytes, budget).status == TileStatus::tooLarge);
    budget = {};
    budget.maxDecodedBytes = 1;
    assert(decode(bytes, budget).status == TileStatus::tooLarge);
    budget = {};
    budget.maxDecodePeakBytes = bytes.size();
    assert(decode(bytes, budget).status == TileStatus::tooLarge);
}
}

int main() {
    valid();
    malformed();
    dictionaries();
    rings();
    limits();
}
