/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GraphicsFrameExampleTest {
    @Test
    fun submitTwoQuadsWithOneTexture() {
        val blue = TextureImage(1, 1, byteArrayOf(0, 0, -1, -1))
        val square = TexturedQuad(blue, floatArrayOf(0f, 0f, 8f, 0f, 8f, 8f, 0f, 8f), 1f)
        val second = square.copy(xy = floatArrayOf(8f, 0f, 16f, 0f, 16f, 8f, 8f, 8f), opacity = 0.5f)
        val frame = GraphicsFrame(16, 8, listOf(square, second))
        val cache = TextureSlotCache()
        val vertices = QuadVertexBuffer()
        val textures = mutableMapOf<Int, ByteArray>()

        val staged = cache.stage(frame)
        assertTrue(cache.render(staged, upload = { slot, image ->
            textures[slot] = image.rgba.copyOf()
            true
        }, submit = { slots ->
            val packed = vertices.pack(staged)
            assertEquals(1, textures.size)
            assertContentEquals(blue.rgba, textures[slots[0]])
            assertEquals(slots[0], slots[1])
            assertContentEquals(square.xy + 1f + second.xy + 0.5f, packed)
            assertEquals(0L, cache.atlasSlots)
            true
        }))
        assertFalse(cache.canAdvance(frame, staged))
    }
}
