/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/plane.hpp>

namespace mir {

struct TileAddress {
    std::int64_t x, y;
    bool operator==(const TileAddress&) const = default;
};

struct TileBounds {
    std::int64_t minX, minY, maxX, maxY;
    bool operator==(const TileBounds&) const = default;
};

struct TileDimensions {
    int width, height;
    bool operator==(const TileDimensions&) const = default;
};

// One top-left-origin matrix at a single source level. Bounds are inclusive.
class TileMatrix {
public:
    static std::optional<TileMatrix> localImage(std::int64_t width, std::int64_t height,
                                                int tileWidth, int tileHeight) noexcept;
    static std::optional<TileMatrix> webMercator(int level, int tileWidth, int tileHeight,
                                                 bool wrapX) noexcept;
    TileBounds bounds() const noexcept;
    std::optional<TileAddress> address(std::int64_t x, std::int64_t y) const noexcept;
    std::optional<TileAddress> coveredAddress(std::int64_t x, std::int64_t y,
                                              TileBounds coverage) const noexcept;
    std::optional<TileDimensions> dimensions(std::int64_t x, std::int64_t y) const noexcept;
    std::optional<TileAddress> query(PlanePoint point) const noexcept;

    // Web geographic lookup includes the east and south endpoints and rejects
    // latitudes beyond the XYZ coverage. A wrapped east endpoint selects x=0.
    std::optional<TileAddress> tileAt(LocalPoint longitudeLatitude) const noexcept;

    // Image pixels or geographic (longitude, latitude) degrees. Projection
    // includes the outer edge. Tile lookup uses half-open source extents.
    // Valid polar latitudes clamp to the Mercator boundary.
    std::optional<PlanePoint> forward(LocalPoint coordinates) const noexcept;
    std::optional<LocalPoint> inverse(PlanePoint point) const noexcept;

private:
    // A positive side length identifies a square Web Mercator matrix.
    TileMatrix(std::int64_t side, bool wrap, PlanePoint end, TileDimensions size) noexcept;
    std::int64_t side_;
    bool wrap_;
    PlanePoint end_;
    TileDimensions size_;
};

} // namespace mir
