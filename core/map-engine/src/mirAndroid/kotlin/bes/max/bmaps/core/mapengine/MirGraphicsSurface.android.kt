/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import bes.max.mir.sample.RendererBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

@Composable
internal actual fun MirGraphicsSurface(session: Long?, frame: MirGraphicsFrame?, modifier: Modifier, unavailable: () -> Unit) {
    val currentUnavailable = rememberUpdatedState(unavailable)
    AndroidView(
        factory = { MirRasterView(it) { currentUnavailable.value() } },
        modifier = modifier,
        onRelease = MirRasterView::release,
        update = { it.update(session, frame) },
    )
}

private class MirRasterView(context: Context, private val unavailable: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    private val slots = MirSlotCache()
    private val scope = CoroutineScope(Dispatchers.Main)
    private var retry: Job? = null
    private var host: AndroidMirGraphics? = null
    private var owner = 0L
    private var widthPixels = 0
    private var heightPixels = 0
    private var failed = false
    private var sessionId: Long? = null
    private var released = false
    private var latest: MirGraphicsFrame? = null
    private var submitted: MirGraphicsFrame? = null
    private val reportUnavailable = Runnable { if (failed && !released) unavailable() }

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        resizeSurface(holder, width, height)
    }

    private fun resizeSurface(holder: SurfaceHolder, width: Int, height: Int) {
        if (released || failed || !holder.surface.isValid || width <= 0 || height <= 0) return
        if (owner == 0L) {
            widthPixels = width
            heightPixels = height
            if (retry != null || latest == null) return
            val graphics = AndroidMirGraphics.get(context.applicationContext)
            if (graphics == null) return fail(AndroidMirStatus.OK)
            when (val result = graphics.start(holder.surface, width, height)) {
                is MirSurfaceStart.Started -> {
                    host = graphics
                    owner = result.owner
                }
                is MirSurfaceStart.Busy -> {
                    retry = graphics.availability.retry(scope, result) {
                        retry = null
                        resizeSurface(holder, widthPixels, heightPixels)
                    }
                    return
                }
                MirSurfaceStart.Failed -> return fail(AndroidMirStatus.OK)
            }
        } else if (width != widthPixels || height != heightPixels) {
            val result = MirBgfxAndroidNative.resize(owner, width, height)
            if (result != AndroidMirStatus.OK) {
                fail(result)
                return
            }
            submitted = null
        }
        widthPixels = width
        heightPixels = height
        submitLatest()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = clearSurface()

    override fun onDetachedFromWindow() {
        clearSurface()
        super.onDetachedFromWindow()
    }

    fun update(session: Long?, frame: MirGraphicsFrame?) {
        if (released) return
        if (session == null || frame == null) {
            retry?.cancel()
            retry = null
            val clear = owner != 0L && latest != null
            latest = null
            submitted = null
            removeCallbacks(reportUnavailable)
            if (clear) {
                val status = MirBgfxAndroidNative.frame(owner, widthPixels, heightPixels, IntArray(0), FloatArray(0))
                if (status != AndroidMirStatus.OK) fail(status)
            }
            return
        }
        if (failed && session != sessionId) {
            removeCallbacks(reportUnavailable)
            failed = false
        }
        sessionId = session
        if (failed) return
        latest = frame
        if (owner == 0L) {
            val bounds = holder.surfaceFrame
            resizeSurface(holder, bounds.width(), bounds.height())
        } else submitLatest()
    }

    fun release() {
        released = true
        scope.cancel()
        holder.removeCallback(this)
        clearSurface()
        latest = null
    }

    private fun submitLatest() {
        val frame = latest ?: return
        if (owner == 0L || frame === submitted || frame.width != widthPixels || frame.height != heightPixels) return
        var result = AndroidMirStatus.OK
        val rendered = slots.render(frame, upload = { slot, pixels ->
            result = MirBgfxAndroidNative.upload(owner, slot, pixels.width, pixels.height, pixels.rgba)
            result == AndroidMirStatus.OK
        }, submit = { indices ->
            val vertices = FloatArray(frame.draws.size * 9)
            frame.draws.forEachIndexed { index, draw ->
                val offset = index * 9
                draw.xy.copyInto(vertices, destinationOffset = offset)
                vertices[offset + 8] = draw.opacity
            }
            result = MirBgfxAndroidNative.frame(owner, frame.width, frame.height, indices, vertices)
            result == AndroidMirStatus.OK
        })
        if (rendered) submitted = frame else fail(result)
    }

    private fun fail(result: Int) {
        clearSurface(result)
        failed = true
        latest = null
        post(reportUnavailable)
    }

    private fun clearSurface(result: Int = AndroidMirStatus.OK) {
        removeCallbacks(reportUnavailable)
        retry?.cancel()
        retry = null
        if (owner != 0L) host?.stop(owner, result)
        host = null
        owner = 0L
        widthPixels = 0
        heightPixels = 0
        failed = false
        submitted = null
        slots.reset()
    }
}

private class AndroidMirGraphics(recovery: AndroidMirRecovery) {
    private val renderer = AndroidMirRenderer(recovery.policy) { MirBgfxAndroidNative.stop(it) }
    private val fatalPath = recovery.fatalPath
    val availability get() = renderer.availability

    fun start(surface: Surface, width: Int, height: Int): MirSurfaceStart<Long> = renderer.start { attempt, output ->
        val backend = if (attempt.backend == RendererBackend.Vulkan) 1 else 2
        try {
            MirBgfxAndroidNative.start(surface, width, height, backend, fatalPath, attempt.token, output)
        } catch (_: LinkageError) {
            AndroidMirStatus.UNSUPPORTED
        }
    }

    fun stop(owner: Long, failure: Int) = renderer.stop(owner, failure)

    companion object {
        private var instance: AndroidMirGraphics? = null

        fun get(context: Context): AndroidMirGraphics? = instance ?: openAndroidMirRecovery(context)?.let {
            AndroidMirGraphics(it).also { graphics -> instance = graphics }
        }
    }
}

private object MirBgfxAndroidNative {
    init { System.loadLibrary("mir") }

    external fun start(
        surface: Surface, width: Int, height: Int, backend: Int, path: String, token: String, owner: LongArray,
    ): Int
    external fun resize(owner: Long, width: Int, height: Int): Int
    external fun upload(owner: Long, slot: Int, width: Int, height: Int, pixels: ByteArray): Int
    external fun frame(owner: Long, width: Int, height: Int, slots: IntArray, vertices: FloatArray): Int
    external fun stop(owner: Long): Int
}
