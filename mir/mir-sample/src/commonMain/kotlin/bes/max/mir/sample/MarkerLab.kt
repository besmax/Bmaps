/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        val width = viewport.width.toFloat()
        val height = viewport.height.toFloat()
        val scene = remember { LabViewport() }
        val pin = scene.pin
        val handoff = pin.handoff != null
        LabText(
            if (handoff) "Compose handoff   ·   Tap map to move   ·   Tap pin or panel to save"
            else "MIR   /   Tap map to move   ·   Tap pin for details",
        )
        val side = with(LocalDensity.current) { 68.dp.roundToPx() }
        val gallery = remember(side) { LabGallery<ImageBitmap>(side) }
        val anchor = Offset(width * .5f, maxOf(side.toFloat(), height * .32f))
        val driver = remember { LabDriver() }
        val place = remember { LabPlace("North Beacon") }
        val live = remember(gallery) { LabLive() }
        SideEffect { driver.screenCommitted() }
        AnimatePin(pin, driver)
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged {
            scene.resize(it.width, it.height)
            viewport = it
        }) {
            LabMap(Modifier.matchParentSize().pointerInput(pin, gallery, anchor) {
                detectTapGestures {
                    val local = it - anchor
                    if (!gallery.tap(local.x.toDouble(), local.y.toDouble())) pin.move(it.x, it.y)
                }
            })
            LabPhotos(gallery, anchor, live, Modifier.matchParentSize())
            PinLayer(pin, place, driver)
        }
        LabControls {
            LabButton(if (pin.visible) "Hide pin" else "Show pin") { pin.show(!pin.visible) }
            LabButton(if (handoff) "Exit handoff" else "Handoff", pin::toggleHandoff)
            LabButton(if (driver.compose) "Compose" else "Deterministic") { driver.switch(pin) }
            LabButton(if (gallery.expanded) "Collapse" else "Fan out", gallery::toggle)
            LabButton(when (gallery.clip) {
                PhotoClip.Circle -> "Circle"
                PhotoClip.Square -> "Square"
                is PhotoClip.Rounded -> "Rounded"
            }, gallery::nextClip)
            LabButton("Center") { pin.move(width / 2, height / 2) }
        }
        LabLiveControls(gallery, live)
        LabCounters(driver, gallery)
        LabTiming(live)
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
    BasicText(
        text,
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 5.dp),
        style = TextStyle(Color.White, 13.sp),
    )
}
