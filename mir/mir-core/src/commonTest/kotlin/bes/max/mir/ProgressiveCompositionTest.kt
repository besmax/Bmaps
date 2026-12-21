/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import kotlin.test.*
import bes.max.mir.graphics.*

class ProgressiveCompositionTest {
    @Test fun outgoingAndPreviewRemainInsideTheirRespectiveThemes() {
        val cache = TextureSlotCache()
        val key = Any()
        val preview = TextureImage(1,1, byteArrayOf(0,0,0,-1))
        val page = TextureImage(2048,1024,ByteArray(8*1024*1024),preview)
        val old = TexturedQuad(preview, floatArrayOf(0f,0f,12f,0f,12f,12f,0f,12f), 1f)
        val base = GraphicsFrame(12,12,listOf(old), rasterEnd = 1)
        assertTrue(cache.render(base, { _, _ -> true }, { true }))
        val cursor = old.copy(image = TextureImage(1,1,byteArrayOf(-1,-1,-1,-1)))
        val result = cache.stageTransition(
            ThemeOutput(base.copy(outgoing = listOf(old)), key),
            ThemeOutput(base.copy(draws = listOf(old.copy(image = page))), key), .5, listOf(cursor),
        )
        assertContentEquals(intArrayOf(0,2,127,3,0,2,3,128,4,0), result.packedGroups())
        assertSame(preview, result.frame.draws[2].image)
        assertSame(cursor, result.frame.draws.last())
    }
}
