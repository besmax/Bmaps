/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/camera/plane.hpp>

namespace mir {

/// Integer column and row on a single level.
struct TileAddress {
    std::int64_t x, y;
    bool operator==(const TileAddress&) const = default;
};

/// Inclusive minimum and maximum column and row.
struct TileBounds {
    std::int64_t minX, minY, maxX, maxY;
    bool operator==(const TileBounds&) const = default;
};

/// Width and height in source texels, including partial edge tiles.
struct TileDimensions {
    int width, height;
    bool operator==(const TileDimensions&) const = default;
};

/// One top-left-origin matrix at a single source level. Bounds are inclusive.
class TileMatrix {
public:
    /// Builds an image matrix from positive image and tile dimensions in texels at this level.
    static std::optional<TileMatrix> localImage(std::int64_t width, std::int64_t height,
                                                int tileWidth, int tileHeight) noexcept;
    /// Builds an XYZ matrix at level 0..52. Optional wrapping normalizes columns only.
    static std::optional<TileMatrix> webMercator(int level, int tileWidth, int tileHeight,
                                                 bool wrapX) noexcept;
    /// Returns the inclusive canonical address rectangle.
    TileBounds bounds() const noexcept;
    /// Normalizes wrapping and rejects addresses outside the canonical bounds.
    std::optional<TileAddress> address(std::int64_t x, std::int64_t y) const noexcept;
    /// Tests the canonical address against one inclusive canonical coverage rectangle.
    std::optional<TileAddress> coveredAddress(std::int64_t x, std::int64_t y,
                                              TileBounds coverage) const noexcept;
    /// Returns the actual texel dimensions for this address, clipping at the local image edges.
    std::optional<TileDimensions> dimensions(std::int64_t x, std::int64_t y) const noexcept;
    /// Locates the tile containing a split plane point. Right and bottom edges are exclusive.
    std::optional<TileAddress> query(PlanePoint point) const noexcept;

    /// Web geographic lookup includes the east and south endpoints and rejects
    /// latitudes beyond the XYZ coverage. A wrapped east endpoint selects x=0.
    std::optional<TileAddress> tileAt(LocalPoint longitudeLatitude) const noexcept;

    /// Image pixels or geographic (longitude, latitude) degrees. Projection
    /// includes the outer edge. Tile lookup uses half-open source extents.
    /// Valid polar latitudes clamp to the Mercator boundary.
    std::optional<PlanePoint> forward(LocalPoint coordinates) const noexcept;
    /// Converts an in-bounds plane point to local image texels or longitude and latitude in degrees.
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
