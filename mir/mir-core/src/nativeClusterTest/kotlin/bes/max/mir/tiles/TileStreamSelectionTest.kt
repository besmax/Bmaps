/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import bes.max.mir.graphics.TextureImage
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class TileStreamSelectionTest {
    @Test fun physicalDensityWinsAcrossSparseIdsAndHysteresis() {
        val layer = drawing.copy(levels = listOf(
            TileLevel(1,256,256,256,256,2.0),
            TileLevel(57,512,512,512,512,1.0),
        ))
        val overlay = layer.copy(id = LayerId("overlay"), levels = listOf(TileLevel(4,256,256,256,256,2.0)))
        val order = listOf(TilePlacement(layer.id), TilePlacement(overlay.id))
        fun select(scale: Double, last: Int) = planTiles(listOf(layer, overlay), order,
            small.copy(camera = small.camera.copy(pixelsPerUnit = scale)), limits, mapOf(layer.id to last))
            .cells.associate { it.layer to it.target.address.level }
        assertEquals(mapOf(layer.id to 57, overlay.id to 4), select(1.0, 1))
        assertEquals(1, select(.72, 1)[layer.id])
        assertEquals(57, select(.70, 57)[layer.id])
        assertEquals(1, select(.5, 57)[layer.id])
        assertEquals(57, select(8.0, 1)[layer.id])
    }

    @Test fun sharedBoundaryUsesAbsoluteIndicesWithoutRounding() {
        val start = (1L shl 55) + 1
        val layer = drawing.copy(levels = listOf(TileLevel(5,512,256,256,256,1.0, firstColumn = start)))
        val cells = planTiles(listOf(layer), listOf(TilePlacement(layer.id)),
            SceneViewport(Camera(256.0,128.0,1.0,0.0),2,2),limits).cells
        assertEquals(listOf(start, start+1), cells.map { it.target.address.column })
        assertEquals(cells.first().bounds.right, cells.last().bounds.left)
    }

    @Test fun sameFitAndZoomReplayAsOfflineViewer() = runTest {
        val layer = drawing.copy(
            levels = listOf(TileLevel(13,33L*512,34L*512,512,512,1.0/512, firstColumn = 4771, firstRow = 2366)),
            coverage = listOf(SceneBounds(0.0,0.0,33.0,34.0)),
            reader = TileReader { _, _ -> MirResult.Ok(byteArrayOf(1)) },
            painter = TilePainter { target, _ ->
                MirResult.Ok(TextureImage(target.outputWidth, target.outputHeight, ByteArray(target.size.toInt()) { -1 }))
            },
        )
        val stream = openTileStream(backgroundScope, limits) {}.ok()
        stream.replace(listOf(layer)).ok()
        for (scale in listOf(32.0,320.0,32.0)) {
            stream.update(SceneViewport(Camera(16.5,17.0,scale,0.0),1056,1088), 1).ok()
            var frame: TileFrame
            do {
                frame = stream.acquire(0).ok()
                if (frame.pending) {
                    stream.finish(frame, TileSubmission.Submitted).ok()
                    kotlinx.coroutines.delay(1)
                }
            } while (frame.pending)
            assertFalse(frame.limited)
            val draws = frame.graphics.draws
            assertTrue(draws.size in 1..48 && draws.sumOf { it.image.rgba.size } <= 6 * 1024 * 1024)
            assertTrue(draws.all { it.image.opaque })
            if (scale == 32.0) {
                assertEquals(1056.0 * 1088, draws.sumOf { ((it.xy[4]-it.xy[0]) * (it.xy[5]-it.xy[1])).toDouble() })
            }
            stream.finish(frame, TileSubmission.Submitted).ok()
        }
        stream.close().ok()
    }
}
