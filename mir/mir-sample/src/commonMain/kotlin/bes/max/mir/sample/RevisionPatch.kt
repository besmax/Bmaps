/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

internal fun revisionCell(revision: Long, index: Int): Char {
    val value = revision.toInt()
    val checksum = value xor (value ushr 8) xor (value ushr 16)
    return when (index) {
        0 -> 'G'
        1 -> 'R'
        in 2..25 -> if ((value ushr (25 - index)) and 1 == 1) '1' else '0'
        in 26..33 -> if ((checksum ushr (33 - index)) and 1 == 1) '1' else '0'
        34 -> '1'
        35 -> '0'
        else -> error("Invalid revision cell")
    }
}

fun DrawScope.drawComposeRevision(revision: Long) {
    if (size.width < 240 || size.height < 100) return
    val left = size.width.toInt() / 2 - 108
    repeat(36) { index ->
        val color = when (revisionCell(revision, index)) {
            'R' -> Color.Red
            'G' -> Color.Green
            '1' -> Color.White
            else -> Color.Black
        }
        drawRect(color, Offset(left + index * 6f, 28f), Size(6f, 12f))
    }
}
