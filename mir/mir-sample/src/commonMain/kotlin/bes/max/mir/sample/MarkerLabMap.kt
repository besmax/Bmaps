/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

@Composable
internal fun LabMap(modifier: Modifier) {
    Canvas(modifier) {
        drawRect(Color(0xffeeecdc))
        val w = size.width
        val h = size.height
        fun point(x: Float, y: Float) = Offset(w * x, h * y)
        rotate(-16f) {
            val block = 44.dp.toPx()
            for (i in -40..40) {
                val d = i * block
                drawLine(Color.White, Offset(d, -h), Offset(d, 2 * h), 3.dp.toPx())
                drawLine(Color.White, Offset(-w, d), Offset(2 * w, d), 3.dp.toPx())
            }
        }
        drawCircle(Color(0xffc7dfbb), w * .32f, point(.04f, .22f))
        drawCircle(Color(0xffc7dfbb), w * .28f, point(.83f, .92f))
        repeat(5) {
            drawCircle(Color(0xffb1d3ac), w * (.1f + it * .055f), point(.04f, .22f), style = Stroke(1.dp.toPx()))
        }
        val river = Path().apply {
            moveTo(w * .85f, -h * .1f)
            cubicTo(w * 1.24f, h * .53f, -w * .25f, h * .37f, w * .28f, h * 1.1f)
        }
        drawPath(river, Color(0xff89cede), style = Stroke(46.dp.toPx()))
        drawPath(river, Color(0xffa4deea), style = Stroke(40.dp.toPx()))
        val road = Path().apply {
            moveTo(-w * .1f, h * .76f)
            cubicTo(w * .5f, h * .9f, w * .34f, h * .18f, w * 1.1f, h * .15f)
            moveTo(w * .22f, -h * .1f)
            lineTo(w * .91f, h * 1.1f)
        }
        drawPath(road, Color.White, style = Stroke(11.dp.toPx()))
        drawPath(road, Color(0xffffcd80), style = Stroke(6.dp.toPx()))
        val trail = Path().apply {
            moveTo(0f, h * .43f)
            cubicTo(w * .28f, h * .13f, w * .57f, h * .97f, w, h * .62f)
        }
        drawPath(trail, Lagoon, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        for (x in listOf(.18f, .89f)) {
            val stop = point(x, if (x < .5f) .47f else .68f)
            drawCircle(Color.White, 7.dp.toPx(), stop)
            drawCircle(Lagoon, 4.dp.toPx(), stop)
        }
    }
}

internal fun DrawScope.drawBeacon() {
    val r = size.width * .46f
    val dot = Offset(size.width / 2, r)
    val tip = Path().apply {
        moveTo(dot.x - r * .8f, r * 1.6f)
        lineTo(dot.x, size.height)
        lineTo(dot.x + r * .8f, r * 1.6f)
        close()
    }
    drawPath(tip, Ink)
    drawCircle(Ink, r, dot)
    drawCircle(Color.White, r * .82f, dot)
    drawCircle(Color(0xffed553c), r * .68f, dot)
    drawCircle(Color.White, r * .27f, dot)
}
