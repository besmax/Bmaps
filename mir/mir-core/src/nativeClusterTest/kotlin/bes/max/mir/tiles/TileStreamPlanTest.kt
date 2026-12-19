/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.*
import kotlin.test.*

internal val limits = TileLimits(2, 2, 4, 16384, 100, 48, 6291456, 6291456, 4194304, 16777216, 1048576)
internal val view = SceneViewport(Camera(500.0, 388.5, 1.0, 0.0), 1000, 777)
internal val drawing = TileLayer(
    LayerId("scan"), "image", 1,
    listOf(TileLevel(2, 334, 259, 256, 128, 3.0), TileLevel(9, 1000, 777, 256, 128, 1.0)),
    listOf(SceneBounds(0.0, 0.0, 1000.0, 777.0)),
    TileReader { _, _ -> error("unexpected read") }, TilePainter { _, _ -> error("unexpected paint") },
    1, TileCost(131072, 0, 131072),
)

class TileStreamPlanTest {
    @Test fun oddEdgesAndForcedCoarseClip() {
        val fine = planTiles(listOf(drawing), listOf(TilePlacement(drawing.id)), view, limits)
        assertFalse(fine.limited)
        assertEquals(28, fine.cells.size)
        val edge = fine.cells.single { it.target.address == TileAddress(9, 3, 6) }
        assertEquals(232, edge.target.sourceWidth)
        assertEquals(9, edge.target.sourceHeight)
        val coarse = planTiles(listOf(drawing), listOf(TilePlacement(drawing.id, forcedLevel = 2)), view, limits)
        assertEquals(6, coarse.cells.size)
        assertEquals(1000.0, coarse.cells.maxOf { it.clips.single().right })
        assertEquals(1002.0, coarse.cells.maxOf { it.bounds.right })
    }

    @Test fun rotationAndOverlappingCoverage() {
        val layer = drawing.copy(coverage = drawing.coverage + drawing.coverage)
        val rotated = SceneViewport(Camera(256.0, 128.0, 1.0, 45.0), 64, 64)
        val cells = planTiles(listOf(layer), listOf(TilePlacement(layer.id)), rotated, limits).cells
        assertEquals(4, cells.size)
        assertTrue(cells.all { it.clips.size == 1 })
        assertTrue(planTiles(listOf(layer), listOf(TilePlacement(layer.id)), view, limits.copy(maxPlanWork = 2)).limited)
    }

    @Test fun invalidScaleAndLastColumn() {
        assertFalse(drawing.copy(levels = listOf(drawing.levels.last().copy(unitsPerPixel = Double.NaN))).valid())
        assertFalse(drawing.copy(levels = listOf(drawing.levels.last().copy(firstColumn = Long.MAX_VALUE))).valid())
    }
}
