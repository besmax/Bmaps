/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MirClusterIndexTest {
    @Test
    fun preservesSignedIdsGroupsCentroidsAndPixelRadiusAcrossTheBridge() = withIndex { index ->
        val group = Long.MAX_VALUE
        val nearby = MirClusterPoint(Long.MIN_VALUE, 10.0, 20.0, group)
        val peer = MirClusterPoint(Long.MAX_VALUE, 12.0, 24.0, group)
        val excluded = MirClusterPoint(-7, 11.0, 22.0, group, clusterable = false)
        val otherGroup = MirClusterPoint(9_007_199_254_740_993L, 11.0, 22.0, group - 1)
        index.replace(listOf(peer, otherGroup, excluded, nearby))

        val nodes = index.query(0.0, 0.0, 40.0, 40.0, 2.0, 4.0, 2.0)
        val joined = nodes.single { it.count == 2 }
        assertTrue(joined.id == nearby.id || joined.id == peer.id)
        assertEquals(11.0, joined.x)
        assertEquals(22.0, joined.y)
        assertEquals(kotlin.math.sqrt(.5), joined.radiusPx, 1e-12)
        assertContentEquals(longArrayOf(Long.MIN_VALUE, Long.MAX_VALUE), index.members(joined.key))
        assertEquals(setOf(excluded.id, otherGroup.id), nodes.filter { it.count == 1 }.map { it.id }.toSet())
        assertEquals(4, index.query(0.0, 0.0, 40.0, 40.0, 2.0, 1.0, 2.0).size)
        assertEquals(4, index.query(0.0, 0.0, 40.0, 40.0, 2.0, 4.0, 2.0, selectedId = Long.MIN_VALUE).size)
        assertEquals(3, index.query(0.0, 0.0, 40.0, 40.0, 2.0, 4.0, 2.0).size)
    }

    @Test
    fun invalidInputKeepsTheLastResultAndReplacementInvalidatesItsMembership() = withIndex { index ->
        val point = MirClusterPoint(13, 1.0, 1.0)
        index.replace(listOf(point))
        val original = index.queryWorld().single()

        assertFailsWith<IllegalArgumentException> { index.replace(listOf(point, point.copy(x = 2.0))) }
        assertFailsWith<IllegalArgumentException> { index.replace(listOf(point.copy(x = Double.NaN))) }
        assertFailsWith<IllegalArgumentException> { index.query(0.0, 0.0, 10.0, 10.0, 1.0, 0.0, 2.0) }
        assertContentEquals(longArrayOf(13), index.members(original.key))
        assertEquals(listOf(original), index.queryWorld())

        index.replace(emptyList())
        assertContentEquals(longArrayOf(), index.members(original.key))
        assertTrue(index.queryWorld().isEmpty())
        assertEquals(13L, original.id)
    }

    @Test
    fun bulkReplacementAndMembershipPreserveAllIds() = withIndex { index ->
        val ids = LongArray(10_000) { Long.MIN_VALUE + it }
        index.replace(List(ids.size) { MirClusterPoint(ids[it], 1.0, 1.0) })

        val node = index.queryWorld().single()
        assertEquals(ids.size, node.count)
        assertContentEquals(ids, index.members(node.key))
        assertTrue(index.query(5.0, 5.0, 6.0, 6.0, 1.0, 1.0, 2.0).isEmpty())
        assertContentEquals(longArrayOf(), index.members(node.key))
    }

    @Test
    fun closeIsIdempotentAndDoesNotAffectOtherOwners() = withIndex { index ->
        withIndex { other ->
            other.replace(listOf(MirClusterPoint(42, 1.0, 1.0)))
            index.replace(listOf(MirClusterPoint(13, 1.0, 1.0)))
            val key = index.queryWorld().single().key
            index.close()
            index.close()

            assertFailsWith<IllegalStateException> { index.replace(emptyList()) }
            assertFailsWith<IllegalStateException> { index.queryWorld() }
            assertFailsWith<IllegalStateException> { index.members(key) }
            assertEquals(42L, other.queryWorld().single().id)
        }
    }

    private fun MirClusterIndex.queryWorld() = query(0.0, 0.0, 10.0, 10.0, 1.0, 1.0, 2.0)

    private inline fun withIndex(block: (MirClusterIndex) -> Unit) {
        val index = MirClusterIndex()
        try {
            block(index)
        } finally {
            index.close()
        }
    }
}
