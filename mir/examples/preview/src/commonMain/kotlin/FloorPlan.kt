/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package preview

import bes.max.mir.*

internal fun raster(color: (Int, Int) -> Int): ByteArray {
    val pixels = ByteArray(256 * 256 * 4)
    for (y in 0..255) for (x in 0..255) {
        val offset = (y * 256 + x) * 4
        val rgb = color(x, y)
        pixels[offset] = (rgb shr 16).toByte()
        pixels[offset + 1] = (rgb shr 8).toByte()
        pixels[offset + 2] = rgb.toByte()
        pixels[offset + 3] = -1
    }
    return pixels
}

private val rooms = SceneImage(256, 256, raster { x, y ->
    when {
        x !in 12..243 || y !in 12..243 -> 0x203446
        x in 124..131 && y !in 108..147 -> 0x203446
        y in 124..131 && x !in 60..195 -> 0x203446
        x < 128 -> 0xd8eee6
        else -> 0xffe6bc
    }
})

internal fun floorPlan(selected: Boolean): SceneFrame {
    val scene = MirScene()
    val icon = SceneImage(1, 1, if (selected) byteArrayOf(5, 96, -1, -1) else byteArrayOf(-1, 72, 32, -1))
    val gate = SceneMarker("gate", ScenePoint(128.0, 128.0), icon, 28.0)
    scene.replaceLayers(listOf(
        ImageLayer("rooms", rooms, SceneBounds(0.0, 0.0, 256.0, 256.0)),
        MarkerLayer("doors", listOf(gate)),
    ))
    return scene.frame(SceneViewport(Camera(128.0, 128.0, 1.0, 0.0), 256, 256))
}
