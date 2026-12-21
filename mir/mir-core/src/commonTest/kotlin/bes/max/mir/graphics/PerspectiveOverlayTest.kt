/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.test.*

class PerspectiveOverlayTest {
    @Test fun stagedOverlayBoundarySurvivesPacking() {
        val image = TextureImage(1, 1, byteArrayOf(-1,-1,-1,-1))
        val quad = TexturedQuad(image, floatArrayOf(0f,0f,8f,0f,8f,8f,0f,8f), 1f)
        val frame = GraphicsFrame(600, 400, listOf(quad, quad, quad), rasterEnd = 1, backdrop = listOf(quad))
        val cache = TextureSlotCache()
        val staged = cache.stageTiles(frame)
        val view = PerspectiveView(staged.width, staged.height, 42)
        val color = 0xff101318.toInt()
        val scene = view.compose(staged).withSurfaceBackground(color, screenStart = staged.draws.size - 2)
        assertContentEquals(intArrayOf(-4, 3, 42, 600, 400, color, 2), scene.packedGroups())
        assertFailsWith<IllegalArgumentException> { scene.stage(cache) }
        assertFailsWith<IllegalArgumentException> { scene.withSurfaceBackground(color, -1) }
        assertFailsWith<IllegalArgumentException> { scene.withSurfaceBackground(color, 5) }
    }
}
