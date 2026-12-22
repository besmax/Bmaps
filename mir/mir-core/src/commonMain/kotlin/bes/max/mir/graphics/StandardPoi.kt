/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.math.abs

/** Optional cartographic icon set. Keys describe uses, independent of source feature schemas. */
object StandardPoi {
    private val levels = linkedMapOf(
        "food" to 14, "lodging" to 13, "transport" to 12, "health" to 12,
        "outdoors" to 12, "shopping" to 14, "parking" to 15, "bicycle_parking" to 17,
        "water" to 15, "toilets" to 15, "cafe" to 15, "education" to 14,
        "culture" to 13, "fuel" to 14, "information" to 15,
    )

    /** Creates a single-owner catalog retaining up to four pages, including a neutral fallback. */
    fun pages(): PoiIconPages = PoiIconPages(levels.keys.toList(), poiArtwork("other"), ::poiArtwork)
        .apply { retainedPages = 4 }

    /** Tests [icon] against integer camera [zoom]. Unknown keys require explicit [includeOther]. */
    fun visible(icon: String, zoom: Int, includeOther: Boolean = false): Boolean =
        levels[icon]?.let { zoom >= it } ?: includeOther
}

private fun poiArtwork(category: String): TextureImage {
    val color = when (category) {
        "food" -> 0x96581d
        "lodging" -> 0x7249a0
        "transport" -> 0x306991
        "health" -> 0xa44252
        "outdoors" -> 0x387448
        "shopping" -> 0x904579
        "parking", "bicycle_parking", "fuel" -> 0x275da5
        "water", "toilets", "information" -> 0x007895
        "education", "culture" -> 0x794b97
        "cafe" -> 0x985223
        else -> 0x4c6169
    }
    val side = 32
    val pixels = ByteArray(side * side * 4)
    for (row in 0 until side) for (col in 0 until side) {
        var ink = 0
        var white = 0
        for (dy in 0..1) for (dx in 0..1) {
            val x = col + .25f + dx * .5f - 16f
            val y = row + .25f + dy * .5f - 16f
            val distance = x * x + y * y
            if (distance > 225f) continue
            if (distance >= 182.25f || glyph(category, x, y)) white++ else ink++
        }
        val base = (row * side + col) * 4
        for (channel in 0..2) {
            val component = (color ushr (16 - channel * 8)) and 255
            pixels[base + channel] = ((white * 255 + ink * component) / 4).toByte()
        }
        pixels[base + 3] = ((white + ink) * 255 / 4).toByte()
    }
    return TextureImage(side, side, pixels)
}

private fun glyph(category: String, x: Float, y: Float): Boolean = when (category) {
    "food" -> (x in -5f..-3f && y in -7f..7f) || (x in -7f..-1f && y in -2f..0f) ||
        ((x in -7f..-6f || x in -2f..-1f) && y in -7f..-2f) ||
        (x in 3f..5f && y in -7f..7f) || (x in 1f..3f && y in -5f..1f)
    "lodging" -> (x in -8f..-6f && y in -6f..6f) || (x in 6f..8f && y in -2f..6f) ||
        (abs(x) <= 7f && y in 0f..3f) || (x in -5f..-2f && y in -4f..-1f) ||
        (x in 0f..6f && y in -3f..0f)
    "transport" -> (abs(x) <= 6f && y in -7f..5f && !(abs(x) <= 4f && y in -5f..-1f)) ||
        (abs(x) in 3f..5f && y in 5f..7f)
    "health" -> (abs(x) <= 2f && abs(y) <= 7f) || (abs(x) <= 7f && abs(y) <= 2f)
    "outdoors" -> y in -7f..6f && abs(x) <= (y + 7f) * .63f && !(y > 0 && abs(x) < y * .5f)
    "shopping" -> (abs(x) <= 6f && y in -2f..7f) ||
        (abs(x) <= 4f && y in -7f..-2f && !(abs(x) <= 2f && y > -5f))
    "parking" -> parking(x,y)
    "bicycle_parking" -> ring(abs(x)-5f,y-3f,3.8f) ||
        (x in -5f..4f && abs(y+1f) <= 1f) || (y in -6f..3f && abs(x-3f-y*.55f) < 1f) ||
        (y in -5f..3f && abs(x+3f-y*.38f) < 1f)
    "water" -> (y in -9f..1f && abs(x) <= (y+9f)*.6f) || x*x+(y-2f)*(y-2f) <= 34f
    "toilets" -> (abs(x) in 2f..6f && y in -2f..8f) ||
        (abs(x) in 1f..7f && y in -2f..2f) || ring(abs(x)-4f,y+6f,1.2f)
    "cafe" -> (x in -7f..4f && y in -4f..4f) || ring(x-5f,y+1f,3f) ||
        (abs(x) <= 8f && y in 6f..8f)
    "education" -> abs(x)+2f*abs(y+3f) <= 10f || (y in 1f..5f && abs(x) <= 6f && abs(x)+2f*y >= 7f)
    "culture" -> (y in -8f..-3f && abs(x) <= (y+8f)*2f) ||
        (abs(x) <= 8f && y in 5f..7f) || (y in -2f..5f && (abs(x) <= 1f || abs(x) in 4f..6f))
    "fuel" -> (x in -7f..2f && abs(y) <= 8f && !(x in -5f..0f && y in -6f..-2f)) ||
        (x in 5f..7f && y in -4f..5f) || (x in 2f..7f && y in 4f..6f) ||
        (x in 3f..7f && abs(x-y-10f) < 1.4f)
    "information" -> (abs(x) <= 1.6f && y in -2f..7f) || x*x+(y+6f)*(y+6f) <= 4f
    else -> x * x + y * y <= 16f
}

private fun ring(x: Float, y: Float, radius: Float): Boolean =
    abs(x*x+y*y-radius*radius) <= 2f*radius

private fun parking(x: Float, y: Float): Boolean =
    (x in -5f..-2f && abs(y) <= 8f) ||
        (x in -2f..5f && y in -8f..2f && !(x < 2f && y in -5f..-1f))
