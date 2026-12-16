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

[[nodiscard]] std::optional<std::int64_t> lastTileIndex(int level) noexcept;
[[nodiscard]] std::optional<std::int64_t> tileDifference(std::int64_t tile, std::int64_t origin) noexcept;

// The tile is the floor of the coordinate. Its fraction must be in [0, 1).
struct PlaneAxis {
    std::int64_t tile{};
    double fraction{};
    bool operator==(const PlaneAxis&) const = default;
};

struct PlanePoint {
    PlaneAxis x, y;
    bool operator==(const PlanePoint&) const = default;
};

struct LocalPoint {
    double x{}, y{};
    bool operator==(const LocalPoint&) const = default;
};

struct GpuPoint {
    float x, y;
};

// Both points use the same tile grid. Local pixels are relative to the origin
// and independent of the number of source texels in a tile.
struct PlaneTransform {
    PlanePoint origin;
    double pixelsPerTile;

    [[nodiscard]] std::optional<LocalPoint> project(PlanePoint point) const noexcept;
    [[nodiscard]] std::optional<PlanePoint> unproject(LocalPoint pixels) const noexcept;
    [[nodiscard]] std::optional<GpuPoint> projectToGpu(PlanePoint point) const noexcept;
};

} // namespace mir
