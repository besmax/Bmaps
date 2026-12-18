/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Context
import android.graphics.Paint
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.viewinterop.AndroidView
import bes.max.mir.SurfaceToken
import bes.max.mir.createMirSession

@Composable
fun AndroidInteractiveSample(exitLabel: String, reopenLabel: String) {
    InteractiveSample(exitLabel, reopenLabel, factory = ::createMirSession) { frame, modifier, surface ->
        AndroidView(
            factory = { InteractiveSurfaceView(it, surface) },
            modifier = modifier,
            update = { it.render(frame) },
            onRelease = { it.dispose() },
        )
    }
}

private class AndroidSurfaceToken(val surface: Surface) : SurfaceToken

/**
 * Keep the surface behind Compose in a rectangular viewport matching the holder size.
 * The Compose canvas overlays the marker and owns gestures across the whole viewport.
 */
private class InteractiveSurfaceView(context: Context, private val callbacks: SampleSurface) :
    SurfaceView(context), SurfaceHolder.Callback {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val producer = ProbeProducer(currentFrame = { token?.let(callbacks::currentFrame) }) { frame, background, fill, radius ->
        val canvas = holder.lockCanvas() ?: return@ProbeProducer false
        try {
            canvas.drawColor(background)
            paint.color = fill
            canvas.drawCircle(frame.x, frame.y, radius, paint)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
        true
    }
    private var token: AndroidSurfaceToken? = null
    private var widthPixels = 0
    private var heightPixels = 0
    private var visible = false

    init {
        setZOrderOnTop(false)
        holder.addCallback(this)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        reportAvailability()
        producer.setVisible(isVisible)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        token = AndroidSurfaceToken(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        widthPixels = width
        heightPixels = height
        reportAvailability()
        producer.surfaceAvailable(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        clearSurface()
    }

    override fun onDetachedFromWindow() {
        visible = false
        producer.setVisible(false)
        clearSurface()
        super.onDetachedFromWindow()
    }

    fun render(frame: ProbeFrame) {
        if (frame !== DetachedFrame) producer.submit(frame)
    }

    fun dispose() {
        holder.removeCallback(this)
        clearSurface()
        producer.dispose()
    }

    private fun reportAvailability() {
        val active = token ?: return
        if (visible && widthPixels > 0 && heightPixels > 0) {
            callbacks.available(active, widthPixels, heightPixels)
        } else {
            callbacks.unavailable(active)
        }
    }

    private fun clearSurface() {
        producer.surfaceDestroyed()
        token?.let(callbacks::unavailable)
        token = null
        widthPixels = 0
        heightPixels = 0
    }
}
