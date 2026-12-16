/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.sample

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import kotlin.math.roundToLong
import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo
import platform.QuartzCore.CACurrentMediaTime
import platform.UIKit.UIView
import platform.UIKit.UIViewController

interface MetalMotionSink {
    fun submit(frame: MetalMotionFrame)
}

fun MetalMotionController(surface: UIView, sink: MetalMotionSink): UIViewController = ComposeUIViewController {
    if ("lab" in NSProcessInfo.processInfo.arguments) {
        MarkerLab()
        return@ComposeUIViewController
    }
    var open by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        val label = if (open) "exit_sample" else "reopen_sample"
        MotionControl(NSBundle.mainBundle.localizedStringForKey(label, null, null)) { open = !open }
        if (open) MotionViewport(surface, sink)
    }
}

@Composable
private fun MotionViewport(surface: UIView, sink: MetalMotionSink) {
    val player = remember {
        val args = NSProcessInfo.processInfo.arguments
        MetalMotionPlayback(metalMotion(args), "alternate" in args)
    }
    var compact by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<MetalMotionFrame?>(null) }
    val path = remember {
        val args = NSProcessInfo.processInfo.arguments
        when {
            "shared" in args -> MotionPath.Shared
            "unique" in args -> MotionPath.Unique
            "track" in args -> MotionPath.Track
            "polygon" in args -> MotionPath.Polygon
            "clips" in args -> MotionPath.Clips
            "raster" in args -> MotionPath.Raster
            "base" in args -> MotionPath.Base
            "gpu" in args -> MotionPath.Gpu
            "late" in args -> MotionPath.Late
            else -> MotionPath.Live
        }
    }
    val queue = remember { SubmissionQueue<MetalMotionFrame>(path) }
    var submission by remember { mutableStateOf<MetalMotionFrame?>(null) }
    fun display(next: MetalMotionFrame?, reset: Boolean = true) {
        frame = next
        submission = next?.let { queue.submit(it, reset) }
    }
    val current = submission
    val playing = current != null && !player.paused
    LaunchedEffect(playing) {
        if (playing) {
            while (true) withFrameNanos { time ->
                player.tick(time, inputNanos())?.let { display(it, false) }
            }
        }
    }

    val togglePause = {
        val input = inputNanos()
        display(player.togglePause(input))
        println("M27 Metal tap inputNanos=$input paused=${player.paused}")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        MotionControl(if (player.alternate) "B" else "A") { display(player.toggleMode(inputNanos())) }
        MotionControl(arrayOf("↔", "±", "↻", "∑")[player.motion.ordinal]) {
            display(player.nextMotion(inputNanos()))
        }
        MotionControl("↗") { compact = !compact }
        MotionControl(if (player.paused) "▶" else "Ⅱ", togglePause)
    }
    Box(
        Modifier.fillMaxSize().padding(if (compact) 48.dp else 8.dp)
            .clip(RoundedCornerShape(32.dp))
            .onSizeChanged { display(player.resize(it.width, it.height, inputNanos())) },
    ) {
        UIKitView(
            factory = { surface },
            modifier = Modifier.fillMaxSize(),
            properties = UIKitInteropProperties(interactionMode = null),
            update = { if (current != null) sink.submit(current) },
        )
        Canvas(Modifier.fillMaxSize().clickable(onClick = togglePause)) {
            if (path.scene != 0) return@Canvas
            frame?.let { drawn ->
                drawComposeRevision(drawn.revision)
                if (path != MotionPath.Gpu && path != MotionPath.Base) drawCircle(Color.Magenta, 16f, Offset(drawn.marker.x, drawn.marker.y), style = Stroke(4f))
            }
        }
    }
}

@Composable
private fun MotionControl(label: String, onClick: () -> Unit) {
    BasicText(
        label,
        Modifier.clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        style = TextStyle(color = Color.White),
    )
}

// Compose frame time drives the trajectory. The input and Metal presentedTime use Core Animation seconds.
private fun inputNanos() = (CACurrentMediaTime() * 1e9).roundToLong()
