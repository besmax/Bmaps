/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private object DualNative {
    init { System.loadLibrary("mir") }

    external fun start(
        surface: Surface, width: Int, height: Int, scene: LongArray, gles: Boolean, owner: LongArray,
    ): String
    external fun add(owner: Long, surface: Surface, width: Int, height: Int): Int
    external fun remove(owner: Long): Int
    external fun resizeSecondary(owner: Long, width: Int, height: Int): Int
    external fun frame(owner: Long, first: LongArray, second: LongArray?): Int
}

private class SurfaceDriver(private val report: (String) -> Unit) : DualDriver<Surface> {
    override fun start(surface: Surface, width: Int, height: Int, scene: LongArray, gles: Boolean): Long {
        val token = LongArray(1)
        report(DualNative.start(surface, width, height, scene, gles, token))
        return token[0]
    }

    override fun add(owner: Long, surface: Surface, width: Int, height: Int): Int {
        val code = DualNative.add(owner, surface, width, height)
        Log.i("MirBackend", "add $width $height => $code")
        if (code == DualDriver.RETRY_GLES) report("Vulkan secondary unavailable, trying GLES")
        return code
    }

    override fun remove(owner: Long) = DualNative.remove(owner)

    override fun resize(owner: Long, secondary: Boolean, width: Int, height: Int): Int =
        if (secondary) DualNative.resizeSecondary(owner, width, height)
        else BackendNative.resize(owner, width, height)

    override fun frame(owner: Long, primary: LongArray, secondary: LongArray?) =
        DualNative.frame(owner, primary, secondary)

    override fun stop(owner: Long) = BackendNative.stop(owner)
}

@Composable
internal fun DualSample() {
    var diagnostic by remember { mutableStateOf("") }
    val frames = remember {
        DualFrames {
            diagnostic = it
            Log.i("MirBackend", it)
        }
    }
    DisposableEffect(frames) { onDispose { frames.close() } }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        BasicText(diagnostic, maxLines = 1, style = TextStyle(color = Color.White))
        MapPanel(0, frames, Modifier.weight(1f))
        MapPanel(1, frames, Modifier.weight(1f))
    }
}

@Composable
private fun MapPanel(index: Int, frames: DualFrames, modifier: Modifier) {
    var inset by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf(true) }
    Column(modifier.fillMaxWidth()) {
        Row {
            MapControl(R.string.resize_map) { inset = !inset }
            MapControl(if (attached) R.string.detach_map else R.string.attach_map) { attached = !attached }
        }
        AndroidView(
            factory = { DualView(it, index, frames) },
            modifier = Modifier.fillMaxSize().padding(horizontal = if (inset) 28.dp else 0.dp),
            onRelease = { it.dispose() },
            update = { view ->
                val visibility = if (attached) SurfaceView.VISIBLE else SurfaceView.INVISIBLE
                if (view.visibility != visibility) {
                    view.visibility = visibility
                    view.post { view.rootView.requestLayout() }
                }
            },
        )
    }
}

@Composable
private fun MapControl(label: Int, action: () -> Unit) {
    BasicText(
        text = stringResource(label),
        modifier = Modifier.clickable(role = Role.Button, onClick = action).padding(14.dp),
        style = TextStyle(color = Color.White),
    )
}

private class DualFrames(report: (String) -> Unit) : Choreographer.FrameCallback {
    val maps = DualController(SurfaceDriver(report)) { stage, code -> report("$stage failed ($code)") }
    private val clock = Choreographer.getInstance()
    private var pending = false

    fun schedule() {
        if (pending) return
        pending = true
        clock.postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        pending = false
        if (maps.draw()) schedule() else Log.i("MirBackend", "stopped")
    }

    fun close() {
        clock.removeFrameCallback(this)
        maps.close()
    }
}

private class DualView(context: Context, private val index: Int, private val frames: DualFrames) :
    SurfaceView(context), SurfaceHolder.Callback {

    init { holder.addCallback(this) }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        Log.i("MirBackend", "change $index $width $height")
        frames.maps.changed(index, holder.surface, width, height)
        frames.schedule()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        Log.i("MirBackend", "destroy $index")
        frames.maps.destroyed(index, holder.surface)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val down = event.actionMasked == MotionEvent.ACTION_DOWN
        if (!down && event.actionMasked != MotionEvent.ACTION_MOVE) return true
        return frames.maps.touch(index, holder.surface, kotlin.math.floor(event.x).toInt(),
            kotlin.math.floor(event.y).toInt(), down)
    }

    fun dispose() {
        holder.removeCallback(this)
        surfaceDestroyed(holder)
    }
}
