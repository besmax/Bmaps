/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose.vector

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CurvedVectorNameTest {
    private val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    @Test
    fun rejectsCollapsedRunAtFloatPrecisionLimit() {
        val end = Offset(268435488f, 0f)
        val image = bes.max.mir.graphics.TextureImage(16, 16, ByteArray(1024))
        assertNull(curvedVectorName(image, listOf(Offset.Zero, end), end))
    }

    @Test
    fun mixedDirectionRunKeepsWholeTextureAndContinuousUvsWhenPathReverses() {
        val image = assertNotNull(vectorNameTexture(measurer, "شارع 12 東京 Café\u0301", 18f))
        val path = listOf(Offset(-200f, 20f), Offset.Zero, Offset(200f, 20f))
        val forward = assertNotNull(curvedVectorName(image, path)).draws
        val backward = assertNotNull(curvedVectorName(image, path.reversed())).draws
        assertTrue(forward.size in 2..32)
        assertEquals(0f, forward.first().uv!![0])
        assertEquals(1f, forward.last().uv!![2])
        forward.forEachIndexed { index, draw ->
            assertSame(image, draw.image)
            assertContentEquals(draw.xy, backward[index].xy)
            if (index > 0) {
                val prior = forward[index-1]
                assertEquals(prior.uv!![2], draw.uv!![0])
                assertEquals(prior.xy[2], draw.xy[0])
                assertEquals(prior.xy[3], draw.xy[1])
                assertEquals(prior.xy[4], draw.xy[6])
                assertEquals(prior.xy[5], draw.xy[7])
            }
        }
        assertTrue(forward.first().xy[3] < forward.first().xy[1])
        assertTrue(forward.last().xy[3] > forward.last().xy[1])
    }

    @Test
    fun rejectsHairpinsSharpBendsAndDegeneracyAndHonorsPreviousAnchor() {
        val image = assertNotNull(vectorNameTexture(measurer, "街道", 18f))
        val path = listOf(Offset(-200f, 0f), Offset.Zero)
        assertNull(curvedVectorName(image, path + Offset(0f, 200f)))
        assertNull(curvedVectorName(image, path + Offset(-200f, 1f)))
        assertNull(curvedVectorName(image, listOf(Offset.Zero, Offset.Zero)))
        val held = assertNotNull(curvedVectorName(image, path, Offset(-60f, 1f)))
        assertEquals(Offset(-60f, 0f), held.center)
        assertEquals(1, held.draws.size)
    }
}
