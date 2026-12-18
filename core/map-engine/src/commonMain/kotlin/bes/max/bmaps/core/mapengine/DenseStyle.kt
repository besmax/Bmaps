/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import bes.max.mir.VectorStyle
import kotlin.math.pow

internal class DenseStyle(
    val palette: VectorStyle,
    val lineNames: Boolean,
) {
    val paints get() = palette.paints
    val background get() = palette.background
}

internal fun denseStyle(level: Int): DenseStyle {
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
    val style = VectorStyle(0xfff5f3ea.toInt(), paints).withVisibility("building", level >= 13)
    return DenseStyle(style, lineNames = level >= 13)
}
