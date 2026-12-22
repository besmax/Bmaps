/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels

internal class NameAtlas {
    private class Page(val image: MirPixels, val regions: Map<MirPixels, FloatArray>)
    private val pages = ArrayDeque<Page>()

    fun pack(draws: List<MirGraphicsQuad>): List<MirGraphicsQuad> {
        if (draws.size < 2) return draws
        val images = draws.map { it.image }.distinct()
        if (images.size == 1) return draws
        val page = pages.firstOrNull { it.regions.keys.containsAll(images) } ?: create(images) ?: return draws
        pages.remove(page)
        pages.addFirst(page)
        if (pages.size > 2) pages.removeLast()
        return draws.map { draw ->
            val region = page.regions.getValue(draw.image)
            val uv = draw.uv?.let { strip ->
                FloatArray(8) { i ->
                    val axis = i % 2
                    region[axis] + strip[i] * (region[4 + axis] - region[axis])
                }
            } ?: region
            draw.copy(image = page.image, uv = uv)
        }
    }

    private fun create(images: List<MirPixels>): Page? {
        val positions = mutableMapOf<MirPixels, Pair<Int, Int>>()
        var x = 1
        var y = 1
        var height = 0
        for (image in images.sortedByDescending { it.height }) {
            if (image.width + 2 > WIDTH) return null
            if (x + image.width >= WIDTH) {
                y = height + 1
                x = 1
            }
            height = maxOf(height, y + image.height + 1)
            if (height > MAX_HEIGHT) return null
            positions[image] = x to y
            x += image.width + 2
        }
        val pixels = ByteArray(WIDTH * height * 4)
        val regions = positions.mapValues { (image, point) ->
            val (left, top) = point
            val stride = image.width * 4
            for (row in 0 until image.height) {
                image.rgba.copyInto(pixels, ((top + row) * WIDTH + left) * 4, row * stride, (row + 1) * stride)
            }
            val l = left.toFloat() / WIDTH
            val t = top.toFloat() / height
            val r = (left + image.width).toFloat() / WIDTH
            val b = (top + image.height).toFloat() / height
            floatArrayOf(l,t,r,t,r,b,l,b)
        }
        return Page(MirPixels(WIDTH, height, pixels), regions)
    }

    private companion object {
        const val WIDTH = 1024
        const val MAX_HEIGHT = 256
    }
}
