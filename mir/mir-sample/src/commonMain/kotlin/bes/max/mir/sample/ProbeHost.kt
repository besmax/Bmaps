/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@Composable
fun ProbeHost(initialAlternate: Boolean = false, initialMotion: Motion = Motion.Pan, content: @Composable (Boolean, ProbeFrame, Modifier) -> Unit) {
    var alternate by remember { mutableStateOf(initialAlternate) }
    var motion by remember { mutableStateOf(initialMotion) }
    var compact by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var frame by remember { mutableStateOf(ProbeFrame(0, 0f, 0f)) }
    LaunchedEffect(size, alternate, motion, paused) {
        if (size == IntSize.Zero) return@LaunchedEffect
        val start = withFrameNanos { it }
        if (!paused) {
            while (true) withFrameNanos {
                frame = reference(motion, start, it, size.width, size.height)
            }
        }
    }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Control(if (alternate) "B" else "A") { alternate = !alternate }
            Control(arrayOf("↔", "±", "↻", "∑")[motion.ordinal]) {
                motion = Motion.entries[(motion.ordinal + 1) % Motion.entries.size]
            }
            Control("↗") { compact = !compact }
            Control(if (paused) "▶" else "Ⅱ") { paused = !paused }
        }
        Box(Modifier.fillMaxSize().padding(if (compact) 48.dp else 8.dp)
            .clip(RoundedCornerShape(32.dp)).onSizeChanged { size = it }) {
            key(alternate) { content(alternate, frame, Modifier.fillMaxSize()) }
            Canvas(Modifier.fillMaxSize().clickable { paused = !paused }) {
                drawCircle(Color.Magenta, 16f, Offset(frame.x, frame.y), style = Stroke(4f))
            }
        }
    }
}

@Composable
private fun Control(symbol: String, onClick: () -> Unit) {
    BasicText(symbol, Modifier.clickable(onClick = onClick).padding(16.dp), style = TextStyle(color = Color.White))
}
