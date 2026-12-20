/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileStreamConsumerTest {
    @Test fun managedRasterAndSyntheticVectorShareOneView() = runTest {
        val renderer = openMirRenderer(backgroundScope, limits.copy(maxWorkingBytes = 256L shl 20)).ok()
        val grid = TileGrid("document", 1, listOf(TileLevel(4,512,512,512,512,1.0)), drawing.coverage)
        val raster = MirTileSource.raster(grid, TileReader { _, _ -> MirResult.Ok(ByteArray(512*512*4)) })
        val roads = layer("paths", line(8))
        val style = VectorFeatureStyle(0xff112233.toInt(), listOf(VectorRule(VectorPaint("paths", -1, 4.0))))
        val vector = MirTileSource.vector(grid.copy(sourceId = "paths"), TileReader { _, _ -> MirResult.Ok(roads) },
            listOf("paths"), style, 1)
        renderer.layers {
            tileLayer("scan", raster)
            tileLayer("overlay", vector, opacity = .5f)
        }.ok()
        renderer.update(small, 1).ok()
        var pending = true
        while (pending) {
            assertEquals(1L, renderer.awaitFrame())
            renderer.draw(0) { frame ->
                pending = frame.pending
                if (!pending) {
                    assertEquals(2, frame.graphics.draws.size)
                    assertFalse(frame.graphics.draws.first().image.opaque)
                    val overlay = frame.graphics.draws.last()
                    assertEquals(.5f, overlay.opacity)
                    assertEquals(0x11, overlay.image.rgba.first().toInt())
                    assertTrue(overlay.image.opaque)
                }
                TileSubmission.Submitted
            }.ok()
        }
        renderer.suspendSurface(1).ok()
        renderer.close().ok()
    }
}
