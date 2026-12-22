/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.mir.VectorStyle
import kotlin.math.pow

internal class DenseStyle(
    val palette: VectorStyle,
    val lineNames: Boolean,
) {
    val paints get() = palette.paints
    val background get() = palette.background
}

internal fun denseStyle(level: Int, night: Boolean = false): DenseStyle {
    val scale = when {
        level < 9 -> 0.45
        level < 14 -> 0.5 + (level - 9) * 0.1
        else -> 2.0.pow((level - 14).coerceAtMost(3) / 2.0)
    }
    val paints = OfflineVectorStyle.paints.map { rule ->
        when (rule.layer) {
            "transportation", "road" -> rule.copy(width = rule.width?.times(scale))
            "waterway" -> rule.copy(width = rule.width?.times(scale.coerceAtLeast(0.75)))
            else -> rule
        }
    }
    val outlined = mutableSetOf<String>()
    val palette = if (night) paints.map { paint ->
        val color = when (paint.layer) {
            "ocean", "water" -> 0xff102f48
            "waterway" -> 0xff377697
            "park", "landcover" -> 0xff23463c
            "building" -> 0xff424b58
            "boundary" -> 0xffac89b0
            "transportation", "road" -> if (outlined.add(paint.layer)) 0xff172332 else 0xffc7ac82
            "landuse" -> 0xff293844
            "land" -> 0xff202c39
            else -> paint.argb.toLong()
        }
        paint.copy(argb = color.toInt())
    } else paints
    val background = if (night) 0xff202c39 else 0xfff5f3ea
    val style = VectorStyle(background.toInt(), palette).withVisibility("building", level >= 13)
    return DenseStyle(style, lineNames = level >= 13)
}
