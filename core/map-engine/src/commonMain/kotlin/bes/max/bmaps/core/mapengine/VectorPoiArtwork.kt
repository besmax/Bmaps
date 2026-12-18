/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.graphics.PoiIconPages
import kotlin.math.abs

internal fun mapPoiCategory(raw: String?): String = when (raw?.lowercase()) {
    "food", "food_and_drink", "cafe", "restaurant", "fast_food", "bar", "pub", "bakery" -> "food"
    "lodging", "accommodation", "hotel", "hostel", "motel", "guest_house" -> "lodging"
    "transport", "bus", "bus_stop", "bus_station", "railway", "station", "airport", "aerodrome", "aerodrome_label", "parking" -> "transport"
    "health", "healthcare", "hospital", "clinic", "doctor", "doctors", "pharmacy" -> "health"
    "outdoors", "park", "peak", "mountain_peak", "viewpoint", "camp_site", "picnic_site", "shelter" -> "outdoors"
    "shopping", "shop", "mall", "supermarket", "convenience", "grocery" -> "shopping"
    else -> "other"
}

internal fun vectorPoiPages() = PoiIconPages(
    listOf("food", "lodging", "transport", "health", "outdoors", "shopping"),
    poiArtwork("other"), ::poiArtwork,
)

private fun poiArtwork(category: String): MirPixels {
    val color = when (category) {
        "food" -> 0x96581d
        "lodging" -> 0x7249a0
        "transport" -> 0x306991
        "health" -> 0xa44252
        "outdoors" -> 0x387448
        "shopping" -> 0x904579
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
    return MirPixels(side, side, pixels)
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
    else -> x * x + y * y <= 16f
}
