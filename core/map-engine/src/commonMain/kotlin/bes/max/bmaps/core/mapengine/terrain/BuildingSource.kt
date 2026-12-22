/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.terrain

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.tiles.VectorDetail
import bes.max.mir.VectorFeature
import bes.max.mir.VectorFeatures
import bes.max.mir.VectorKind
import kotlin.math.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun parentWindow(column: Long, row: Long, columns: Double, rows: Double, detail: VectorDetail): MapWindow {
    val x = column-detail.x
    val y = row-detail.y
    return MapWindow(x/columns,y/rows,(x+detail.factor)/columns,(y+detail.factor)/rows)
}

internal data class BuildingParent(val layer: String, val window: MapWindow)

internal data class BuildingSource(val window: MapWindow, val data: VectorFeatures, val layer: String)

private fun VectorFeature.metres(key: String) = properties[key]?.value?.toString()?.toDoubleOrNull()

private class Candidate(val score: Double, val shape: BuildingShape)

internal suspend fun buildingFaces(
    sources: List<BuildingSource>,
    field: FieldTerrain,
    focus: MapWindow,
): List<TerrainFace> {
    val candidates = mutableListOf<Candidate>()
    val area = field.bounds
    val width = area.right-area.left
    val height = area.bottom-area.top
    val centerX = (focus.left+focus.right)/2
    val centerY = (focus.top+focus.bottom)/2
    for ((tile, data) in sources) {
        val w = tile.right-tile.left
        val h = tile.bottom-tile.top
        for (feature in data.features) {
            if (feature.layer != "building" || feature.kind != VectorKind.POLYGON) continue
            currentCoroutineContext().ensureActive()
            if (feature.properties["hide_3d"]?.value == true) continue
            val roof = feature.metres("render_height") ?: feature.metres("height") ?: continue
            val base = feature.metres("render_min_height") ?: feature.metres("min_height") ?: 0.0
            if (roof !in 0.1..1500.0 || base !in 0.0..roof) continue
            var rings = mutableListOf<List<MapPoint>>()
            var score = 0.0
            fun finish() {
                if (rings.isNotEmpty() && score > 0) candidates.add(Candidate(score, BuildingShape(rings,base,roof)))
                rings = mutableListOf()
                score = 0.0
            }
            feature.forEachPath { start, count ->
                if (count < 3) return@forEachPath
                var twiceArea = 0.0
                var minX = Double.POSITIVE_INFINITY
                var minY = Double.POSITIVE_INFINITY
                var maxX = Double.NEGATIVE_INFINITY
                var maxY = Double.NEGATIVE_INFINITY
                var previous = start+count-1
                for (i in start until start+count) {
                    val x = feature.x(i).toDouble()
                    val y = feature.y(i).toDouble()
                    twiceArea += feature.x(previous)*y-feature.y(previous)*x
                    minX = min(minX,x)
                    minY = min(minY,y)
                    maxX = max(maxX,x)
                    maxY = max(maxY,y)
                    previous = i
                }
                if (twiceArea > 0) {
                    finish()
                    val u = (minX+maxX)/2
                    val v = (minY+maxY)/2
                    // One source parent owns the buffered polygon, independent of overzoom children.
                    if (u < 0 || u >= 1 || v < 0 || v >= 1 || count > 256) return@forEachPath
                    val dx = (tile.left + w*u-centerX)/(focus.right-focus.left)
                    val dy = (tile.top + h*v-centerY)/(focus.bottom-focus.top)
                    if (abs(dx) > 1.5 || abs(dy) > 1.5) return@forEachPath
                    score = sqrt(twiceArea)*roof/(.04+dx*dx+dy*dy)
                }
                if (score <= 0) return@forEachPath
                if (count > 256 || candidates.size >= 12000) {
                    score = 0.0
                    return@forEachPath
                }
                rings.add(List(count) { i ->
                    MapPoint((tile.left + w*feature.x(start+i)-area.left)/width,
                        (tile.top + h*feature.y(start+i)-area.top)/height)
                })
            }
            finish()
        }
    }
    val result = mutableListOf<TerrainFace>()
    for (candidate in candidates.sortedByDescending { it.score }) {
        currentCoroutineContext().ensureActive()
        val budget = 7000-result.size
        if (budget < 7) break
        result.addAll(candidate.shape.mesh(field,budget))
    }
    return result
}
