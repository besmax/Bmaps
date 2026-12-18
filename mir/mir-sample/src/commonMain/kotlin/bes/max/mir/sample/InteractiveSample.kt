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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import bes.max.mir.MirError
import bes.max.mir.MirResult
import bes.max.mir.MirSession
import kotlinx.coroutines.awaitCancellation
import kotlin.time.TimeSource

/**
 * Creates and closes a session on the UI thread for each visit to the viewport.
 * Content must apply the provided modifier to the producer viewport. Frames use local physical
 * pixels and place the marker outside the viewport while the surface is unavailable.
 */
@Composable
fun InteractiveSample(
    exitLabel: String,
    reopenLabel: String,
    factory: () -> MirResult<MirSession>,
    content: @Composable (ProbeFrame, Modifier, SampleSurface) -> Unit,
) {
    var open by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        BasicText(
            text = if (open) exitLabel else reopenLabel,
            modifier = Modifier.clickable(role = Role.Button) { open = !open }.padding(16.dp),
            style = TextStyle(color = Color.White),
        )
        if (open) ActiveSample(factory, content)
    }
}

@Composable
private fun ActiveSample(
    factory: () -> MirResult<MirSession>,
    content: @Composable (ProbeFrame, Modifier, SampleSurface) -> Unit,
) {
    var session by remember(factory) { mutableStateOf<InteractiveSession?>(null) }
    var failure by remember(factory) { mutableStateOf<MirError?>(null) }
    LaunchedEffect(factory) {
        when (val result = factory()) {
            is MirResult.Err -> failure = result.reason
            is MirResult.Ok -> {
                val mir = result.value
                val active = InteractiveSession(mir::attach, mir::detach, mir::snapshot, mir::submit, mir::close)
                try {
                    session = active
                    awaitCancellation()
                } finally {
                    active.close()
                }
            }
        }
    }

    session?.let { active ->
        key(active) { SampleViewport(active.frame, active, active::transform, content) }
    }
    failure?.let { BasicText("Mir: ${it.name}", Modifier.padding(16.dp), style = TextStyle(color = Color.White)) }
}

@Composable
private fun SampleViewport(
    frame: ProbeFrame?,
    surface: SampleSurface,
    transform: (Offset, Offset, Float, Float, Long) -> Unit,
    content: @Composable (ProbeFrame, Modifier, SampleSurface) -> Unit,
) {
    val gestureClock = remember { TimeSource.Monotonic.markNow() }
    Box(Modifier.fillMaxSize().padding(8.dp).clipToBounds()) {
        content(frame ?: DetachedFrame, Modifier.matchParentSize(), surface)
        Canvas(Modifier.matchParentSize().pointerInput(transform) {
            detectTransformGestures { centroid, pan, zoom, rotation ->
                transform(centroid, pan, zoom, rotation, gestureClock.elapsedNow().inWholeNanoseconds)
            }
        }) {
            frame?.let { drawCircle(Color.Magenta, 16f, Offset(it.x, it.y), style = Stroke(4f)) }
        }
    }
}

internal val DetachedFrame = ProbeFrame(0, -32f, -32f)
