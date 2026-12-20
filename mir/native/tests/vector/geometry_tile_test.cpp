/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/geometry_tile.hpp"

#include <cassert>
#include <type_traits>

using namespace mir;
using namespace mir::mvt;

int main() {
    // Two buffered lines with the same source ID and a point without one.
    std::vector<uint8_t> bytes{
        26, 63, 120,2, 10,1,'r', 40,16,
        18,16, 8,42, 18,2,0,0, 24,2, 34,6,9,1,16,10,34,0,
        18,16, 8,42, 18,2,0,0, 24,2, 34,6,9,0,12,10,32,0,
        18,7, 24,1, 34,3,9,4,6,
        26,4,'n','a','m','e', 34,3,10,1,'A',
    };
    auto decoded = decodeGeometry(bytes);
    assert(decoded.status == TileStatus::ok && decoded.tile);
    auto tile = std::move(decoded.tile);
    auto tight = geometryLimits();
    tight.maxDecodePeakBytes = bytes.size() + sizeof(GeometryTile) - 1;
    assert(decodeGeometry(bytes, tight).status == TileStatus::tooLarge);
    tight = geometryLimits();
    tight.maxDecodedBytes = tile->chargedBytes() - 1;
    assert(decodeGeometry(bytes, tight).status == TileStatus::tooLarge);
    auto empty = geometryLimits();
    empty.maxDecodedBytes = empty.maxDecodePeakBytes = sizeof(GeometryTile);
    assert(decodeGeometry({}, empty).tile->chargedBytes() == sizeof(GeometryTile));
    bytes.clear();
    bytes.shrink_to_fit();
    static_assert(!std::is_copy_constructible_v<GeometryTile>);
    assert(tile->chargedBytes() > sizeof(GeometryTile));
    assert(tile->layers().size() == 1 && tile->layers()[0].extent == 16);
    const auto* first = tile->feature({0,0});
    const auto* second = tile->feature({0,1});
    assert(first && second && first != second && first->id == 42 && second->id == 42);
    assert((first->points.front() == Point{-1,8}) && first->starts.size() == 1);
    assert(!tile->feature({0,2})->id);
    assert(std::get<std::string>(*tile->property({0,1}, "name")) == "A");
    assert(!tile->property({0,2}, "name") && !tile->property({0,0}, "missing"));
    assert(!tile->feature({0,3}) && !tile->feature({1,0}) && !tile->property({1,1}, "name"));
    std::vector<uint8_t> labels(16897);
    std::vector<float> output(14);
    assert(writeGeometryPaths(*tile, {"r\0",2}, output, labels) == 14);
    assert(output[0] == 0 && output[3] == -1.f/16 && output[4] == .5f);
    assert(writeGeometryPaths(*tile, {"x\0r\0",4}, output, labels) == 14);
    assert(output[0] == 1 && output[7] == 1);
    assert(writeGeometryPaths(*tile, {"x\0",2}, output, labels) == 0);
    assert(tile->feature({0,0}) == first);
    const uint8_t malformed[]{26,1,128};
    auto error = decodeGeometry(malformed);
    assert(error.status == TileStatus::corrupt && !error.tile);
    assert(decodeGeometry({}).tile->layers().empty());
    auto limits = geometryLimits();
    limits.maxDecodedBytes = sizeof(GeometryTile)-1;
    auto exhausted = decodeGeometry({}, limits);
    assert(exhausted.status == TileStatus::tooLarge && !exhausted.tile);
}
