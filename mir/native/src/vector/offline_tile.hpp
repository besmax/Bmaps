/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "mvt.hpp"

namespace mir::mvt {
/// Accept raw PBF or one gzip member. Both encoded and expanded data must
/// fit the per-tile input limit, including empty tiles.
Result decodeOffline(std::span<const std::uint8_t> bytes, TileDecodeLimits limits = {});
}
