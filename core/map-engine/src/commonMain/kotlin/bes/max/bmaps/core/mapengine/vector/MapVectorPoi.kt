/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.screenPosition
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.camera.contentPoint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import bes.max.mir.ScenePoint
import bes.max.mir.VectorFeature
import bes.max.mir.graphics.PoiGrid
import bes.max.mir.graphics.PoiIconPages
import bes.max.mir.graphics.PoiSymbol
import bes.max.mir.graphics.placePois

internal data class MapVectorPoi(
    val category: String,
    val point: MapPoint,
    override val opacity: Float,
    val feature: VectorFeature? = null,
    private val artwork: String? = null,
) : PoiSymbol {
    override val icon get() = artwork ?: category
    override val x get() = point.x
    override val y get() = point.y
    override val priority get() = if (category == "other") -1 else 0
    override val stableId get() = feature?.id?.toLong() ?: 0L
}

internal typealias PoiCandidates = bes.max.mir.graphics.PoiCandidates<MapVectorPoi>
internal typealias PlacedVectorPoi = bes.max.mir.graphics.PlacedPoi<MapVectorPoi>

@Composable
internal fun projectedVectorPois(
    pois: List<MapVectorPoi>,
    camera: MapCameraSnapshot,
    labels: List<MirGraphicsQuad>,
    enabledCategories: Set<String>? = null,
    scale: Float = 1f,
): List<PlacedVectorPoi> {
    val pages = remember { vectorPoiPages() }
    val pixels = LocalDensity.current.density * 18f * scale
    return remember(pois, camera, labels, enabledCategories, pixels, pages) {
        vectorPoiDraws(pois, camera, labels, enabledCategories, pixels, pages)
    }
}

internal fun vectorPoiDraws(
    pois: List<MapVectorPoi>,
    camera: MapCameraSnapshot,
    labels: List<MirGraphicsQuad>,
    enabledCategories: Set<String>?,
    pixels: Float,
    pages: PoiIconPages,
): List<PlacedVectorPoi> {
    return pages.placePois(pois, camera.layout.width, camera.layout.height, pixels, labels,
        project = {
            if (enabledCategories != null && it.category !in enabledCategories) return@placePois null
            val center = camera.screenPosition(it.point)
            if (center.x.isFinite() && center.y.isFinite()) ScenePoint(center.x.toDouble(), center.y.toDouble()) else null
        },
        inside = if (camera.pyramid.contentBounds == null) null else { x, y ->
            camera.contentPoint(x.toDouble(), y.toDouble()) != null
        },
    )
}

internal fun MapCameraSnapshot.poiGrid() =
    PoiGrid.forSpan(visibleWindow.right - visibleWindow.left, visibleWindow.bottom - visibleWindow.top)

internal fun preparePois(grid: PoiGrid, collect: ((MapVectorPoi) -> Unit) -> Unit) = grid.prepare(collect)

internal fun distributedPois(pois: List<MapVectorPoi>, camera: MapCameraSnapshot) = camera.poiGrid().order(pois)
