/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstdint>
#include <optional>

namespace mir {

/// Returns the last index of a power-of-two grid at level 0..63, or nullopt outside that range.
[[nodiscard]] std::optional<std::int64_t> lastTileIndex(int level) noexcept;
/// Computes tile minus origin, returning nullopt if the signed 64-bit difference overflows.
[[nodiscard]] std::optional<std::int64_t> tileDifference(std::int64_t tile, std::int64_t origin) noexcept;

/// The tile is the floor of the coordinate. Its fraction must be in [0, 1).
struct PlaneAxis {
    std::int64_t tile{};
    double fraction{};
    bool operator==(const PlaneAxis&) const = default;
};

/// World position with independent integer tile and fractional coordinates on each axis.
struct PlanePoint {
    PlaneAxis x, y;
    bool operator==(const PlanePoint&) const = default;
};

/// Double-precision pair; projection results are physical-pixel offsets from the chosen origin.
struct LocalPoint {
    double x{}, y{};
    bool operator==(const LocalPoint&) const = default;
};

/// Float representation of a projected offset for graphics submission.
struct GpuPoint {
    float x, y;
};

/// Both points use the same tile grid. Local pixels are relative to the origin
/// and independent of the number of source texels in a tile.
struct PlaneTransform {
    PlanePoint origin;
    double pixelsPerTile;

    /// Projects relative to origin with a positive finite pixelsPerTile. Invalid or unrepresentable offsets return nullopt.
    [[nodiscard]] std::optional<LocalPoint> project(PlanePoint point) const noexcept;
    /// Adds a physical-pixel offset to origin and normalizes each fraction to [0, 1).
    [[nodiscard]] std::optional<PlanePoint> unproject(LocalPoint pixels) const noexcept;
    /// Projects before narrowing to floats. Rejects values outside the finite float range.
    [[nodiscard]] std::optional<GpuPoint> projectToGpu(PlanePoint point) const noexcept;
};

} // namespace mir
