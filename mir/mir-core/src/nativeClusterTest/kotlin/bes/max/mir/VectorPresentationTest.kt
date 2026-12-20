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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class VectorPresentationTest {
    private val presentation = VectorPresentation()
    private val fill = VectorPaint("land", 0xff008800.toInt())
    private val road = VectorPaint("road", 0xff111111.toInt(), 20.0)

    private fun square(vararg inner: Int): ByteArray = message(
        18, byteArrayOf(24, 3) + message(34, 9, 0, 0, 26, 32, 0, 0, 32, 31, 0, 15, *inner),
    )

    private fun place(drawing: VectorDrawing) =
        VectorPlacement(drawing, 0.0, 0.0, 512.0, 0.0, 0.0, 512.0)

    @Test fun closesRingsAndUsesNonzeroWindingAcrossAllPathsOfOneFeature() {
        // The inner square runs counterclockwise in the first tile and clockwise in the second.
        val hole = square(9, 8, 23, 26, 0, 16, 16, 0, 0, 15, 15)
        val nested = square(9, 8, 23, 26, 16, 0, 0, 16, 15, 0, 15)
        fun polygon(record: ByteArray): VectorPlacement {
            val tile = requireNotNull(decodeVectorFeatures(layer("land", record), listOf("land")))
            return place(tile.evaluate(VectorStyle(-1, listOf(fill))))
        }
        assertTrue(presentation.present(1, listOf(polygon(hole))))
        assertTrue(presentation.query(1, 256.0, 256.0).isEmpty())
        assertEquals("land", presentation.query(1, 64.0, 256.0).single().layer)
        assertTrue(presentation.present(2, listOf(polygon(nested))))
        assertEquals("land", presentation.query(2, 256.0, 256.0).single().layer)
    }

    @Test fun returnsOriginalFeaturesOnceInReverseDrawOrderEvenWithoutIds() {
        val roads = layer("road", line(8, message(18, 0, 0)) + line(8) +
            message(26, "name".encodeToByteArray()) + message(34, message(10, "Main".encodeToByteArray())))
        val tile = requireNotNull(decodeVectorFeatures(roads + layer("land", square()), listOf("road", "land")))
        val style = VectorStyle(-1, listOf(road, fill, road.copy(width = 4.0)))
        assertTrue(presentation.present(1, listOf(place(tile.evaluate(style)))))
        val hits = presentation.query(1, 256.0, 256.0)
        assertEquals(listOf("road", "road", "land"), hits.map { it.layer })
        assertSame(tile.features[1], hits[0])
        assertSame(tile.features[0], hits[1])
        assertNull(hits[0].id)
        assertEquals(VectorValue.Text("Main"), hits[1].properties["name"])
        assertEquals(listOf("land", "road", "road"), presentation.query(1, 256.0, 263.0).map { it.layer })
        assertSame(hits.last(), presentation.query(1, 256.0, 256.0, setOf("land")).single())
        assertTrue(presentation.query(1, 256.0, 256.0, emptySet()).isEmpty())
        assertTrue(presentation.present(2, listOf(place(tile.evaluate(style.withVisibility("road", false))))))
        assertSame(hits.last(), presentation.query(2, 256.0, 256.0).single())
    }

    @Test fun filtersAndHighlightsOneOfTwoFeaturesWithTheSameSourceId() {
        val id = byteArrayOf(8, 42)
        val roads = layer("road", line(8, id + message(18, 0, 0)) + line(8, id) +
            message(26, "open".encodeToByteArray()) + message(34, 56, 1))
        val tile = requireNotNull(decodeVectorFeatures(roads, listOf("road")))
        val style = VectorFeatureStyle(-1, listOf(VectorRule(road, VectorFilter.Has("open"))))
        assertTrue(presentation.present(1, listOf(place(tile.evaluate(style, 3.0)))))
        val selected = presentation.query(1, 256.0, 256.0).single()
        assertSame(tile.features.first(), selected)
        val drawing = tile.evaluate(VectorStyle(-1, listOf(road)))
        assertTrue(presentation.present(2, listOf(place(drawing))))
        assertEquals(tile.features.reversed(), presentation.query(2, 256.0, 256.0))
        assertTrue(presentation.present(3, listOf(place(drawing.highlight(selected, 0xffff8800.toInt())))))
        assertEquals(tile.features, presentation.query(3, 256.0, 256.0))
    }

    @Test fun checksRoundCapsAndJoinsAtChildScaleAndIgnoresUnpaintedGeometry() {
        // (4,8) to (8,8) to (8,12) in an extent of 16.
        val bend = message(18, 24, 2, 34, 8, 9, 8, 16, 18, 8, 0, 0, 8)
        val tile = requireNotNull(decodeVectorFeatures(layer("road", bend + square()), listOf("road")))
        val fragment = place(tile.evaluate(VectorStyle(-1, listOf(road))))
        assertTrue(presentation.present(1, listOf(fragment)))
        assertSame(tile.features.first(), presentation.query(1, 120.0, 256.0).single())
        assertSame(tile.features.first(), presentation.query(1, 262.0, 250.0).single())
        assertTrue(presentation.query(1, 264.0, 248.0).isEmpty())
        assertTrue(presentation.query(1, 192.0, 320.0).isEmpty())
        assertTrue(presentation.present(2, listOf(fragment.copy(scale = 2))))
        assertTrue(presentation.query(2, 120.0, 256.0).isEmpty())
        assertSame(tile.features.first(), presentation.query(2, 124.0, 256.0).single())
    }

    @Test fun inverseProjectsSkewedFragmentsAndAssignsSharedEdgesToOneClip() {
        fun tile() = requireNotNull(decodeVectorFeatures(layer("land", square()), listOf("land")))
        fun fragment(tile: VectorFeatures) = VectorPlacement(
            tile.evaluate(VectorStyle(-1, listOf(fill))),
            600.0, 100.0, 600.0, 612.0, 344.0, 228.0, .25, .25, .75, .75,
        )
        val first = tile()
        val second = tile()
        assertTrue(presentation.present(1, listOf(fragment(first), fragment(second))))
        val hits = presentation.query(1, 472.0, 292.0)
        assertEquals(2, hits.size)
        assertSame(second.features.single(), hits.first())
        assertSame(first.features.single(), hits.last())
        assertEquals(hits, presentation.query(1, 536.0, 388.0))
        assertTrue(presentation.query(1, 472.0, 548.0).isEmpty())
        assertTrue(presentation.query(1, 408.0, 452.0).isEmpty())
    }

    @Test fun retainsOnlyTheLatestValidFrameAndSnapshotsTheFragmentList() {
        val tile = requireNotNull(decodeVectorFeatures(layer("road", line(8)), listOf("road")))
        val fragment = place(tile.evaluate(VectorStyle(-1, listOf(road))))
        val fragments = mutableListOf(fragment)
        assertTrue(presentation.present(7, fragments))
        fragments.clear()
        assertFalse(presentation.present(6, emptyList()))
        assertFalse(presentation.present(7, emptyList()))
        for (invalid in listOf(fragment.copy(rightX = 0.0), fragment.copy(top = .9, bottom = .8),
            fragment.copy(left = -.1), fragment.copy(originY = Double.NaN), fragment.copy(scale = 0))) {
            assertFalse(presentation.present(8, listOf(fragment, invalid)))
        }
        assertSame(tile.features.single(), presentation.query(7, 256.0, 256.0).single())
        assertTrue(presentation.query(7, Double.NaN, 256.0).isEmpty())
        assertTrue(presentation.query(8, 256.0, 256.0).isEmpty())
        assertTrue(presentation.present(8, emptyList()))
        assertTrue(presentation.query(7, 256.0, 256.0).isEmpty())
        assertTrue(presentation.query(8, 256.0, 256.0).isEmpty())
    }
}
