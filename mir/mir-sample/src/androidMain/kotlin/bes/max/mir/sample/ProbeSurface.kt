/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun ProbeSurface(alternate: Boolean, frame: ProbeFrame, modifier: Modifier) {
    if (alternate) {
        AndroidView(
            factory = ::SurfaceProbeView,
            modifier = modifier,
            update = { it.producer.submit(frame) },
            onRelease = { it.dispose() },
        )
    } else {
        AndroidView(
            factory = ::TextureProbeView,
            modifier = modifier,
            update = { it.producer.submit(frame) },
            onRelease = { it.dispose() },
        )
    }
}

private class TextureProbeView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    val producer = canvasProducer(::lockCanvas, ::unlockCanvasAndPost)

    init {
        surfaceTextureListener = this
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        producer.setVisible(isVisible)
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        producer.surfaceAvailable(width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        producer.surfaceChanged(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        producer.surfaceDestroyed()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    fun dispose() {
        surfaceTextureListener = null
        producer.dispose()
    }
}

private class SurfaceProbeView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {
    val producer = canvasProducer(holder::lockCanvas, holder::unlockCanvasAndPost)

    init {
        holder.addCallback(this)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        producer.setVisible(isVisible)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val bounds = holder.surfaceFrame
        producer.surfaceAvailable(bounds.width(), bounds.height())
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        producer.surfaceChanged(width, height)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        producer.surfaceDestroyed()
    }

    fun dispose() {
        holder.removeCallback(this)
        producer.dispose()
    }
}

private fun canvasProducer(lock: () -> Canvas?, unlockAndPost: (Canvas) -> Unit): ProbeProducer {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    return ProbeProducer { frame, background, fill, radius ->
        val canvas = lock() ?: return@ProbeProducer false
        try {
            canvas.drawColor(background)
            paint.color = fill
            canvas.drawCircle(frame.x, frame.y, radius, paint)
        } finally {
            unlockAndPost(canvas)
        }
        true
    }
}
