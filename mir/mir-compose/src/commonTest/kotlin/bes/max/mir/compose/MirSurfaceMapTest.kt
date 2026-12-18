/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

/** Exercises measured overlay placement independently of the platform surface. */
class MirSurfaceMapTest {
    /** Preserves list order at equal depth, absolute pixels and partially visible children. */
    @Test
    fun measuredMarkersClipAndReplaceThePreviousHitSizes() {
        val positions = linkedMapOf(
            "left" to Offset(-9.4f, 2.6f),
            "middle" to Offset(20.5f, 5f),
            "right" to Offset(100f, 10f),
            "above" to Offset(5f, -10f),
            "front" to Offset(99.1f, 49.2f),
        )
        val size = IntSize(10, 10)
        val sizes = mutableMapOf("removed" to size)
        val placed = mutableListOf<Triple<Int, IntOffset, Float>>()
        fun render(ids: List<String>) {
            placeSurfaceMarkers(
                markers = ids,
                viewport = IntSize(100, 50),
                sizes = sizes,
                markerKey = { it },
                markerOffset = { id, measured ->
                    assertEquals(size, measured)
                    positions.getValue(id)
                },
                markerZIndex = { if (it == "front") 3f else -1f },
                sizeAt = { size },
            ) { index, offset, zIndex -> placed.add(Triple(index, offset, zIndex)) }
        }
        render(positions.keys.toList())
        assertEquals(positions.keys.associateWith { size }, sizes)
        assertEquals(listOf(
            Triple(0, IntOffset(-9, 3), -1f),
            Triple(1, IntOffset(21, 5), -1f),
            Triple(4, IntOffset(99, 49), 3f),
        ), placed)
        render(emptyList())
        assertEquals(emptyMap(), sizes)
    }
}
