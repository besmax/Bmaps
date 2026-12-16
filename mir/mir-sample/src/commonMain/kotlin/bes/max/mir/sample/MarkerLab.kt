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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Ink = Color(0xff133746)
internal val Lagoon = Color(0xff0a726c)

@Composable
fun MarkerLab() {
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        LabText("MIR    /    Marker lab      ·      Tap the map to move")
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val pin = remember(width, height) { LabPin(width * 0.39f, height * 0.6f).apply { show(true) } }
        val side = with(LocalDensity.current) { 68.dp.roundToPx() }
        val gallery = remember(side) { LabGallery<ImageBitmap>(side) }
        val anchor = Offset(width * .5f, maxOf(side.toFloat(), height * .32f))
        AnimatePin(pin)
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { viewport = it }) {
            LabMap(Modifier.matchParentSize().pointerInput(pin, gallery, anchor) {
                detectTapGestures {
                    val local = it - anchor
                    if (!gallery.tap(local.x.toDouble(), local.y.toDouble())) pin.move(it.x, it.y)
                }
            })
            LabPhotos(gallery, anchor, Modifier.matchParentSize())
            PinLayer(pin.pose) { pin.show(false) }
        }
        LabControls {
            LabButton(if (pin.visible) "Hide pin" else "Show pin") { pin.show(!pin.visible) }
            LabButton(if (gallery.expanded) "Collapse" else "Fan out", gallery::toggle)
            LabButton(when (gallery.clip) {
                PhotoClip.Circle -> "Circle"
                PhotoClip.Square -> "Square"
                is PhotoClip.Rounded -> "Rounded"
            }, gallery::nextClip)
            LabButton("Center") { pin.move(width / 2, height / 2) }
        }
        LabText("Photo   /   " + (gallery.selected ?: "Tap the stack to select"))
    }
}

@Composable
private fun AnimatePin(pin: LabPin) {
    LaunchedEffect(pin, pin.flight) {
        val flight = pin.flight
        val start = withFrameNanos { it }
        do {
            val elapsed = withFrameNanos { ((it - start) / 1_000_000).toInt() }
            if (flight != pin.flight) break
            pin.sample(elapsed)
        } while (elapsed < FlightMs)
    }
}

@Composable
private fun PinLayer(pose: MarkerPose, activate: () -> Unit) {
    Canvas(
        Modifier.size(48.dp, 56.dp).graphicsLayer {
            translationX = pose.x - size.width / 2
            translationY = pose.y - size.height
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleX = pose.scale
            scaleY = pose.scale
            alpha = pose.opacity
            rotationZ = pose.degrees
        }.clickable(enabled = pose.opacity > 0, role = Role.Button, onClickLabel = "Hide beacon", onClick = activate),
    ) {
        drawBeacon()
    }
}

@Composable
internal fun LabControls(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
internal fun LabButton(label: String, onClick: () -> Unit) {
    BasicText(
        label,
        Modifier.background(Lagoon, RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        style = TextStyle(Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
internal fun LabText(text: String) {
    BasicText(text, Modifier.padding(horizontal = 14.dp, vertical = 7.dp), style = TextStyle(Color.White, 13.sp))
}
