/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VectorNameTest {
    @Test
    fun bufferedRoadReturnsConnectedChildFragmentsEvenAwayFromOwnedAnchor() {
        // Extent 16, from (-2,4) via (6,3) to (18,4).
        val tile = byteArrayOf(26,36,120,2,10,1,114,40,16,18,16,18,2,0,0,24,2,34,8,9,3,8,18,16,1,24,2,
            26,4,110,97,109,101,34,3,10,1,65)
        val layers = listOf("r")
        val paths = requireNotNull(decodeVectorPaths(tile, layers, lineNames = true))
        val left = paths.namesForChild(2, 0, 0, layers).single()
        val right = paths.namesForChild(2, 1, 0, layers).single()
        assertEquals("r", left.layer)
        assertEquals("A", right.text)
        assertEquals(3, left.path.size)
        assertEquals(0.0, left.path.first().x)
        assertEquals(1.0, left.path.last().x)
        assertEquals(0.0, right.path.first().x)
        assertEquals(left.path.last().y, right.path.first().y, 1e-6)
        assertTrue(paths.namesForChild(2, 0, 1, layers).isEmpty())
    }

    @Test
    fun pointBoundaryHasOneOwnerAndChildCoordinates() {
        val paths = VectorPaths(FloatArray(0), 0, listOf("city"), listOf(VectorName("東京", .5, .25)))
        assertTrue(paths.namesForChild(2, 0, 0, listOf("city")).isEmpty())
        assertEquals(VectorName("東京", 0.0, .5), paths.namesForChild(2, 1, 0, listOf("city")).single())
    }
}
