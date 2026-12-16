/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.graphics.Outline
import android.graphics.SurfaceTexture
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun M27Sample(host: AndroidRendererHost, launch: M27Launch, safe: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(true) }
    var texture by rememberSaveable { mutableStateOf(false) }
    var motion by rememberSaveable { mutableStateOf(launch.motion) }
    var compact by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        Control(stringResource(if (open) R.string.exit_sample else R.string.reopen_sample)) { open = !open }
        if (!open) return@Column
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Control(if (texture) "A" else "B") { texture = !texture }
            Control(arrayOf("↔", "±", "↻", "∑")[motion.ordinal]) {
                motion = Motion.entries[(motion.ordinal + 1) % Motion.entries.size]
            }
            Control("↗") { compact = !compact }
            Control(if (paused) "▶" else "Ⅱ") { paused = !paused }
        }
        Box(Modifier.fillMaxSize().padding(if (compact) 48.dp else 8.dp).clip(RoundedCornerShape(32.dp))) {
            key(texture) {
                val viewport = remember {
                    ProbeViewport(M27Run(host, launch.options, texture, safe, launch.path) { Log.i("MirM27", it) })
                }
                DisposableEffect(viewport) { onDispose { viewport.close() } }
                ProbeContent(viewport, texture, motion, paused) { paused = !paused }
            }
        }
    }
}

@Composable
private fun Control(symbol: String, onClick: () -> Unit) {
    BasicText(
        symbol, Modifier.clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        style = TextStyle(color = Color.White),
    )
}

@Composable
private fun ProbeContent(
    viewport: ProbeViewport, texture: Boolean, motion: Motion, paused: Boolean, toggle: () -> Unit,
) {
    AndroidView(
        factory = { context ->
            val view = if (texture) {
                TextureView(context).apply { surfaceTextureListener = viewport }
            } else {
                SurfaceView(context).apply { holder.addCallback(viewport) }
            }
            view.apply {
                outlineProvider = ProbeOutline
                clipToOutline = true
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = {
            if (it is SurfaceView) it.holder.removeCallback(viewport)
            if (it is TextureView) it.surfaceTextureListener = null
            viewport.close()
        },
        update = {},
    )
    LaunchedEffect(viewport.generation, motion, paused) {
        if (!viewport.attached) return@LaunchedEffect
        val start = withFrameNanos { System.nanoTime() }
        if (paused) {
            viewport.freeze(motion, start)
            repeat(32) { withFrameNanos { viewport.poll() } }
        } else {
            while (true) withFrameNanos { viewport.draw(motion, start, System.nanoTime()) }
        }
    }
    Canvas(Modifier.fillMaxSize().clickable(onClick = toggle)) {
        if (viewport.raster) return@Canvas
        viewport.frame?.let {
            drawComposeRevision(it.revision)
            if (!viewport.gpu) drawCircle(Color.Magenta, 16f, Offset(it.marker.x, it.marker.y), style = Stroke(4f))
        }
    }
}

private object ProbeOutline : ViewOutlineProvider() {
    override fun getOutline(view: View, outline: Outline) {
        outline.setRoundRect(0, 0, view.width, view.height, 32f * view.resources.displayMetrics.density)
    }
}

private data class DisplayMarker(val revision: Long, val marker: ProbeFrame)

private class ProbeViewport(private val run: M27Run) :
    SurfaceHolder.Callback, TextureView.SurfaceTextureListener {
    private var textureSurface: Surface? = null
    val raster get() = run.path == MotionPath.Raster
    val gpu get() = run.path == MotionPath.Gpu || run.path == MotionPath.Base
    private var elapsed = 0L
    var generation by mutableStateOf(0L)
        private set
    var frame by mutableStateOf<DisplayMarker?>(null)
        private set
    var attached = false
        private set

    fun poll() = run.poll()

    fun draw(motion: Motion, start: Long, now: Long) {
        poll()
        elapsed = now - start
        frame = run.draw(motion, start, now)?.let { DisplayMarker(run.revision, it) }
    }

    fun freeze(motion: Motion, now: Long) {
        if (frame == null || run.hasDelayedFrame) {
            run.draw(motion, now - elapsed, now, flush = true)?.let {
                frame = DisplayMarker(run.revision, it)
            }
        }
    }

    private fun changed(surface: Surface, width: Int, height: Int) {
        run.changed(surface, width, height)
        attached = width > 0 && height > 0
        frame = null
        generation++
    }

    private fun destroyed() {
        attached = false
        generation++
        frame = null
        run.destroyed()
        textureSurface?.release()
        textureSurface = null
    }

    fun close() {
        run.close()
        destroyed()
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
        changed(holder.surface, width, height)

    override fun surfaceDestroyed(holder: SurfaceHolder) = destroyed()

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        val surface = Surface(texture)
        textureSurface = surface
        changed(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        textureSurface?.let { changed(it, width, height) }
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        destroyed()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
