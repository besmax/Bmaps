/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.overlay.MapMarker
import bes.max.bmaps.core.mapengine.overlay.MapMarkerAnchor
import bes.max.bmaps.core.mapengine.overlay.MapMarkerLayer
import bes.max.bmaps.core.mapengine.overlay.MapMarkerMode
import bes.max.bmaps.core.mapengine.render.MirGeometryCache
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.graphics.MirVertexBuffer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MirLargeSceneTest {
    @Test
    fun fullCatalogAndGroupedRepresentativesKeepExactAdmissionsAcrossMotion() {
        for (members in listOf(1, 100)) {
            val rows = 100_000 / members
            val markers = List(rows) { index ->
                val x = .35 + (index % 100 + .5) * .003
                val y = .35 + (index / 100 + .5) * 30 / rows
                MapMarker(index.toString(), MapPoint(x, y), "", Color.Green, "", MapMarkerAnchor.CENTER, gpu = true)
            }
            val layer = MapMarkerLayer()
            assertEquals(rows, layer.apply(markers))
            val packer = MirVertexBuffer()
            val geometry = MirGeometryCache()
            val cache = MirSlotCache()
            val base = MirGraphicsFrame(1024, 1024, emptyList())
            var uploads = 0
            var digest = 1
            val frames = mutableListOf<LongArray>()
            val poses = listOf(.5 to 0.0, .52 to 0.0, .52 to 28.0, .5 to 28.0)
            repeat(8) { pass ->
                for ((x, angle) in poses) {
                    val half = if (angle == 0.0) .4 else .3
                    val camera = MapCameraSnapshot(
                        1, TilePyramid(ZoomRange(0, 0)), MapViewport(MapPoint(x, .5), .5 / half, angle),
                        MapWindow(x - half, .5 - half, x + half, .5 + half), IntSize(1024, 1024), 4.0, 16.0,
                    )
                    val start = System.nanoTime()
                    val selection = layer.query(camera, MapMarkerMode.Native, true)
                    val selected = System.nanoTime()
                    val overlay = geometry.render(base, camera, emptyList(), selection.markers)
                    val prepared = System.nanoTime()
                    val frame = cache.stage(overlay.frame)
                    lateinit var indices: IntArray
                    assertTrue(cache.render(frame, { _, _ -> uploads++; true }, { indices = it; true }))
                    val vertices = packer.pack(frame)
                    val packed = System.nanoTime()
                    val stats = selection.stats(overlay.markers)
                    assertEquals(rows, stats.visible)
                    assertEquals(minOf(10_000, rows), stats.nativeDrawn)
                    assertEquals(stats.nativeDrawn, indices.size)
                    assertEquals(indices.size * 9, vertices.size)
                    assertEquals(100_000, stats.nativeDrawn * members + stats.overflow * members)
                    assertEquals(1, uploads)
                    digest = digest * 31 + vertices.contentHashCode()
                    digest = digest * 31 + indices.contentHashCode()
                    if (pass >= 3) frames.add(longArrayOf(selected - start, prepared - selected, packed - prepared))
                }
            }
            fun median(index: Int) = frames.map { it[index] }.sorted()[frames.size / 2]
            println("MirReplay members=$members visible=$rows submitted=${minOf(10_000, rows)} " +
                "grouped=${100_000 - rows} omitted=${(rows - 10_000).coerceAtLeast(0)} " +
                "queryNs=${median(0)} geometryNs=${median(1)} packingNs=${median(2)} digest=$digest")
        }
    }
}
