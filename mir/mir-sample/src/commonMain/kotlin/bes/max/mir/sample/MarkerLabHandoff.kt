/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp

@Composable
internal fun LabHandoff(state: MarkerHandoffState, display: LabDisplay, toggleSaved: () -> Unit) {
    val action = if (display.saved) "Unsave" else "Save"
    val status = if (display.saved) "saved" else "unsaved"
    MarkerHandoffHost(
        state = state,
        previewBounds = beaconBounds(display.pose),
        description = "${display.focusId}, $status",
        actionLabel = action,
        onActivate = { toggleSaved() },
        modifier = Modifier.fillMaxSize(),
        map = { selection, activatePreview ->
            if (selection?.showGpuPreview == true) {
                LabBeacon(Modifier.pinPose(display.pose).pointerInput(selection.ownership) {
                    detectTapGestures { activatePreview(BeaconId) }
                })
            }
        },
        panel = {
            BasicText(
                "${display.focusId}   ·   $action",
                Modifier.background(Ink, RoundedCornerShape(16.dp)).padding(horizontal = 24.dp, vertical = 16.dp),
                style = TextStyle(Color.White, 16.sp, fontWeight = FontWeight.Bold),
            )
        },
    )
}

@Composable
private fun beaconBounds(pose: MarkerPose) = with(LocalDensity.current) {
    val halfWidth = BeaconWidth.roundToPx() * pose.scale / 2
    val height = BeaconHeight.roundToPx() * pose.scale
    Matrix().apply { rotateZ(pose.degrees) }
        .map(Rect(-halfWidth, -height, halfWidth, 0f))
        .translate(Offset(pose.x, pose.y))
        .roundToIntRect()
}
