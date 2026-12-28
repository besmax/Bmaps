/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.providers.ProviderConfig

internal fun rasterConfig(config: ProviderConfig, viewport: MapViewport? = null): MapConfig? = try {
    val matrix = config.tileMatrix
    val levels = config.levelLimits
    require(matrix.coordinateSystem == CoordinateSystemId.WebMercator && matrix.tileWidth == matrix.tileHeight)
    val world = viewport ?: MapViewport(MapPoint(config.initialViewport.scrollX, config.initialViewport.scrollY), config.initialViewport.scale)
    val minimum = levels.levelMin
    val maximum = requireNotNull(levels.levelMax)
    require(minimum in 0..52 && maximum in minimum..52)
    // A full world above level 30 cannot fit its base column count in Int. Keep the
    // same XYZ coordinates with a level-zero root and restrict reads to the source.
    val root = if (minimum <= 30) minimum else 0
    val side = 1 shl root
    MapConfig(
        pyramid = TilePyramid(ZoomRange(root, maximum), columns = side, rows = side, tileSize = matrix.tileWidth),
        initialViewport = config.scaleLimits.maxScale?.let { world.copy(scale = world.scale.coerceAtMost(it)) } ?: world,
        minScale = config.scaleLimits.minScale ?: 1.0,
        maxScale = config.scaleLimits.maxScale,
        availableLevels = if (root == minimum) null else (minimum..maximum).toSet(),
    )
} catch (_: IllegalArgumentException) { null }
