/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.FrameSubmission
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache
import bes.max.bmaps.core.mapengine.graphics.MirVertexBuffer

import bes.max.bmaps.core.mapengine.graphics.FrameEffect
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.graphics.canRefine
import bes.max.bmaps.core.mapengine.metrics.measureUpload
import bes.max.bmaps.core.mapengine.graphics.submitPreview
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import android.content.Context
import android.os.Trace
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import bes.max.mir.recovery.RendererBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

actual val supportsMapTilt: Boolean = mirAndroidDriver != bes.max.mir.recovery.RendererImplementation.Direct
internal actual val supportsVectorPair = mirAndroidDriver != bes.max.mir.recovery.RendererImplementation.Direct

@Composable
internal actual fun MirGraphicsSurface(
    session: Long?, frame: MirGraphicsFrame?, capture: MapPresentationCapture?, modifier: Modifier, frames: FrameSubmission, inspection: VectorInspectionState, preview: FrameEffect?, unavailable: () -> Unit,
) {
    val currentUnavailable = rememberUpdatedState(unavailable)
    AndroidView(
        factory = { MirRasterView(it) { currentUnavailable.value() } },
        modifier = modifier,
        onRelease = MirRasterView::release,
        update = {
            it.frames = frames
            it.inspection = inspection
            it.preview = preview
            it.observe(capture)
            it.update(session, frame)
        },
    )
}

private class MirRasterView(context: Context, private val unavailable: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    private val slots = MirSlotCache()
    private val vertexBuffer = MirVertexBuffer()
    private var delayedFrames = 0
    private var nextSample = 0L
    private val scope = CoroutineScope(Dispatchers.Main)
    private var retry: Job? = null
    private var host: AndroidMirGraphics? = null
    private var owner = 0L
    private var widthPixels = 0
    private var heightPixels = 0
    private val sessionState = MirSurfaceSession()
    private var released = false
    private var latest: MirGraphicsFrame? = null
    private var submitted: MirGraphicsFrame? = null
    private var capture: MapPresentationCapture? = null

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        resizeSurface(holder, width, height)
    }

    private fun resizeSurface(holder: SurfaceHolder, width: Int, height: Int) {
        if (released || !sessionState.canRender || !holder.surface.isValid || width <= 0 || height <= 0) return
        if (owner == 0L) {
            widthPixels = width
            heightPixels = height
            if (retry != null || latest == null) return
            val graphics = AndroidMirGraphics.get(context.applicationContext)
            if (graphics == null) return fail(AndroidMirStatus.OK)
            when (val result = graphics.start(holder.surface, width, height)) {
                is MirSurfaceStart.Started -> {
                    sessionState.acquired()
                    host = graphics
                    owner = result.owner
                }
                is MirSurfaceStart.Busy -> {
                    if (!sessionState.allowRetry(result)) return fail(AndroidMirStatus.OK)
                    retry = graphics.availability.retry(scope, result) {
                        retry = null
                        resizeSurface(holder, widthPixels, heightPixels)
                    }
                    return
                }
                MirSurfaceStart.Failed -> return fail(AndroidMirStatus.OK)
            }
        } else if (width != widthPixels || height != heightPixels) {
            val result = MirAndroidNative.resize(owner, width, height)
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

    override fun surfaceDestroyed(holder: SurfaceHolder) = detachSurface()

    override fun onDetachedFromWindow() {
        detachSurface()
        super.onDetachedFromWindow()
    }

    lateinit var frames: FrameSubmission
    lateinit var inspection: VectorInspectionState
    var preview: FrameEffect? = null
    private var confirmed: Any? = null

    private fun releaseConfirmation() {
        confirmed?.let { if (frames.detach(it)) inspection.clearInspection() }
        confirmed = null
    }

    fun observe(next: MapPresentationCapture?) {
        if (released || capture === next) return
        capture?.breakSubmissionSeries()
        capture = next
    }

    fun update(session: Long?, frame: MirGraphicsFrame?) {
        if (released) return
        when (sessionState.update(session, frame, latest, submitted)) {
            MirSurfaceUpdate.Ignore -> Unit
            MirSurfaceUpdate.Clear -> {
                releaseConfirmation()
                retry?.cancel()
                retry = null
                val clear = owner != 0L && latest != null
                latest = null
                submitted = null
                capture?.breakSubmissionSeries()
                if (clear) {
                    submitClear()
                }
            }
            MirSurfaceUpdate.Render -> {
                latest = frame
                val bounds = holder.surfaceFrame
                resizeSurface(holder, bounds.width(), bounds.height())
            }
        }
    }

    fun release() {
        released = true
        scope.cancel()
        holder.removeCallback(this)
        detachSurface()
        capture = null
        latest = null
    }

    private fun submitClear() {
        val result = MirAndroidNative.frame(owner, widthPixels, heightPixels, IntArray(0), FloatArray(0), 0L)
        if (result == AndroidMirStatus.OK) delayedFrames = 0
        else retrySubmission(result, null)
    }

    private fun retrySubmission(result: Int, frame: MirGraphicsFrame?) {
        if (result != AndroidMirStatus.BUSY || delayedFrames >= 2) return fail(result)
        delayedFrames++
        val token = owner
        postOnAnimation {
            if (!released && owner == token && latest === frame) {
                if (frame == null) submitClear() else if (sessionState.canRender) submitLatest()
            }
        }
    }

    private fun submitLatest() {
        val frame = latest ?: return
        if (owner == 0L || frame === submitted) return
        val paired = inspection.paired.value
        val full = androidx.compose.ui.unit.IntSize(widthPixels, heightPixels)
        val expected = if (paired) comparisonPane(full) else full
        if (frame.width != expected.width || frame.height != expected.height) return
        var result = AndroidMirStatus.OK
        val source = preview?.takeIf { supportsVectorPair }?.admit(frame, slots)
        val timed = if (inspection.active.value) kotlin.time.TimeSource.Monotonic.markNow() else null
        MirAndroidNative.indexedSplit(owner, inspection.path.value == MapVectorPath.Split)
        val staged = source.submitPreview(frame, slots) { staged, composed ->
            slots.render(staged, upload = { slot, pixels ->
                val ok = capture.measureUpload(pixels.rgba.size) {
                    result = MirAndroidNative.upload(owner, slot, pixels.width, pixels.height, pixels.rgba)
                    result == AndroidMirStatus.OK
                }
                if (ok) pixels.indexed?.let { MirAndroidNative.indexedUpload(owner, slot, it) }
                ok
            }, submit = { indices ->
                val vertices = vertexBuffer.pack(staged)
                val trace = capture != null && Trace.isEnabled()
                if (trace) Trace.beginSection("Bmaps Mir raster submit")
                try {
                    result = if (composed != null) bes.max.mir.graphics.MirBgfxAndroidNative.composedFrame(
                        owner, widthPixels, heightPixels, indices, vertices, slots.atlasSlots, composed.packedGroups(), paired,
                    ) else if (paired) bes.max.mir.graphics.MirBgfxAndroidNative.pairedFrame(
                        owner, widthPixels, heightPixels, indices, vertices, slots.atlasSlots,
                    ) else MirAndroidNative.frame(owner, widthPixels, heightPixels, indices, vertices, slots.atlasSlots)
                } finally {
                    if (trace) Trace.endSection()
                }
                result == AndroidMirStatus.OK
            })
        } ?: return retrySubmission(result, frame)
        confirmed = frames.confirm(frame, staged, source?.takeIf { it.staged.frame === staged }?.handle, inspection.active.value)
        if (timed != null) {
            val elapsed = timed.elapsedNow().inWholeNanoseconds
            val stats = LongArray(4).takeIf { MirAndroidNative.indexedStats(owner, it) == AndroidMirStatus.OK }
            inspection.submitted(staged, elapsed, stats, capture)
            val now = System.nanoTime()
            if (now >= nextSample && stats != null) {
                val mode = if (paired) "Pair" else inspection.path.value.name
                val metrics = inspection.stats.value
                android.util.Log.i("MirVectorLab", "mode=$mode ns=$now submit=$elapsed indexed=${stats[0]} " +
                    "fallback=${metrics.fallbackTiles} resident=${stats[2]} uploaded=${stats[3]}")
                nextSample = now + 200_000_000L
            }
        }
        delayedFrames = 0
        val more = source.canRefine(slots, frame, staged)
        capture?.recordSubmission(more = more)
        submitted = if (more) staged else frame
        if (more) postOnAnimation {
            if (latest === frame && !released && sessionState.canRender) submitLatest()
        }
    }

    private fun fail(result: Int) {
        clearSurface(result)
        latest = null
        val report = sessionState.fail(unavailable) ?: return
        post { report() }
    }

    private fun detachSurface() {
        sessionState.cancelFailureReport()
        clearSurface()
    }

    private fun clearSurface(result: Int = AndroidMirStatus.OK) {
        releaseConfirmation()
        retry?.cancel()
        retry = null
        if (owner != 0L) host?.stop(owner, result)
        host = null
        owner = 0L
        widthPixels = 0
        heightPixels = 0
        submitted = null
        capture?.breakSubmissionSeries()
        delayedFrames = 0
        slots.reset()
    }
}

private class AndroidMirGraphics(recovery: AndroidMirRecovery) {
    private val renderer = AndroidMirRenderer(recovery.policy, mirAndroidDriver) { MirAndroidNative.stop(it) }
    private val fatalPath = recovery.fatalPath
    val availability get() = renderer.availability

    fun start(surface: Surface, width: Int, height: Int): MirSurfaceStart<Long> = renderer.start open@{ attempt, output ->
        if (!bes.max.mir.mirNativeAvailable()) return@open AndroidMirStatus.UNSUPPORTED
        val backend = if (attempt.backend == RendererBackend.Vulkan) 1 else 2
        try {
            MirAndroidNative.start(surface, width, height, backend, fatalPath, attempt.token, output).also {
                android.util.Log.i(
                    "MirGraphics",
                    "implementation=${attempt.implementation} backend=${attempt.backend} status=$it",
                )
            }
        } catch (error: LinkageError) {
            android.util.Log.e("MirGraphics", "Failed to load ${attempt.implementation} ${attempt.backend}", error)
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
