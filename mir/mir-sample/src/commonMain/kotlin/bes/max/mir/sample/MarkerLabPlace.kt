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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class LabForm(val action: String) {
    Symbol("Show details"),
    Detail("Open live card"),
    Card("Return to symbol"),
}

internal data class LabDisplay(
    val focusId: String,
    val pose: MarkerPose,
    val form: LabForm,
    val saved: Boolean,
) {
    val description get() = "$focusId, ${form.name}, " + if (saved) "saved" else "unsaved"
}

internal class LabPlace(private val name: String) {
    private var form by mutableStateOf(LabForm.Symbol)
    private var saved by mutableStateOf(false)

    fun display(pose: MarkerPose) = LabDisplay(name, pose, form, saved)

    fun next() {
        form = when (form) {
            LabForm.Symbol -> LabForm.Detail
            LabForm.Detail -> LabForm.Card
            LabForm.Card -> LabForm.Symbol
        }
    }

    fun toggleSaved() {
        saved = !saved
    }
}

@Composable
internal fun PinLayer(pin: LabPin, place: LabPlace, driver: LabDriver) {
    val display = place.display(pin.pose)
    val pose = display.pose
    SideEffect { driver.committed(pose) }
    if (pose.opacity <= 0f) return
    val handoff = pin.handoff
    if (handoff != null) {
        LabHandoff(handoff, display, place::toggleSaved)
        return
    }
    // The clickable and its focus target outlive all three content branches.
    key(display.focusId) {
        val marker = remember { FocusRequester() }
        var childFocused by remember { mutableStateOf(false) }
        Column(
            Modifier.pinPose(pose).semantics {
                contentDescription = display.description
                stateDescription = if (display.saved) "Saved" else "Unsaved"
            }.focusRequester(marker).onFocusChanged {
                childFocused = it.hasFocus && !it.isFocused
            }.clickable(
                enabled = pose.opacity > 0f,
                role = Role.Button,
                onClickLabel = display.form.action,
                onClick = {
                    if (childFocused) marker.requestFocus()
                    place.next()
                },
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (display.form == LabForm.Symbol) {
                LabBeacon()
            } else {
                PlaceBubble(display, place::toggleSaved)
            }
        }
    }
}

internal fun Modifier.pinPose(pose: MarkerPose) = graphicsLayer {
    translationX = pose.x - size.width / 2
    translationY = pose.y - size.height
    transformOrigin = TransformOrigin(0.5f, 1f)
    scaleX = pose.scale
    scaleY = pose.scale
    alpha = pose.opacity
    rotationZ = pose.degrees
}

internal val BeaconWidth = 48.dp
internal val BeaconHeight = 56.dp

@Composable
internal fun LabBeacon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(BeaconWidth, BeaconHeight)) { drawBeacon() }
}

@Composable
private fun PlaceBubble(display: LabDisplay, toggleSaved: () -> Unit) {
    Column(
        Modifier.background(Ink, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            display.focusId,
            style = TextStyle(Color.White, 16.sp, fontWeight = FontWeight.Bold),
        )
        if (display.form == LabForm.Card) {
            BasicText(
                "River path   ·   84 m",
                Modifier.padding(vertical = 6.dp),
                style = TextStyle(Color(0xffabead9), 13.sp),
            )
            LabButton(if (display.saved) "Unsave" else "Save", toggleSaved)
        } else {
            BasicText("Open card", style = TextStyle(Color(0xffabead9), 13.sp))
        }
    }
    Canvas(Modifier.size(22.dp, 12.dp)) {
        drawPath(Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width / 2, size.height)
            lineTo(size.width, 0f)
            close()
        }, Ink)
    }
}
