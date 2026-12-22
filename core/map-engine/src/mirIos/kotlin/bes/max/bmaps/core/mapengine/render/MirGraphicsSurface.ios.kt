/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.FrameSubmission
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirSlotCache

import bes.max.bmaps.core.mapengine.graphics.FrameEffect
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.metrics.MetalPresentationObservation
import bes.max.bmaps.core.mapengine.graphics.canRefine
import bes.max.bmaps.core.mapengine.metrics.measureUpload
import bes.max.bmaps.core.mapengine.metrics.observeMetalDrawable
import bes.max.bmaps.core.mapengine.graphics.submitPreview
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import bes.max.mir.MirIosBgfxRaster
import bes.max.mir.MirIosRasterGeometry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import platform.CoreGraphics.CGRectIsEmpty
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.QuartzCore.CAMetalDrawableProtocol
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIView
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

internal class MirFrameGeometry(private val draws: List<MirGraphicsQuad>) : MirIosRasterGeometry {
    override val size get() = draws.size
    override fun uv(index: Int) = draws[index].uv
    override fun xy(index: Int) = draws[index].xy
    override fun opacity(index: Int) = draws[index].opacity
}

actual val supportsMapTilt: Boolean = true
internal actual val supportsVectorPair = false

@Composable
internal actual fun MirGraphicsSurface(
    session: Long?, frame: MirGraphicsFrame?, capture: MapPresentationCapture?, modifier: Modifier, frames: FrameSubmission, inspection: VectorInspectionState, preview: FrameEffect?, unavailable: () -> Unit,
) {
    val onUnavailable = rememberUpdatedState(unavailable)
    UIKitView(
        factory = { MirMetalRasterView { onUnavailable.value() } },
        modifier = modifier,
        properties = UIKitInteropProperties(interactionMode = null),
        update = {
            it.frames = frames
            it.inspection = inspection
            it.preview = preview
            it.observe(capture)
            it.update(session, frame)
        },
        onRelease = { it.dispose() },
    )
}

private class MirPresentationMetalLayer : CAMetalLayer() {
    val observation = MetalPresentationObservation()

    override fun nextDrawable(): CAMetalDrawableProtocol? {
        val binding = observation.binding
        val drawable = super.nextDrawable() ?: return null
        if (binding != null) observeMetalDrawable(drawable) { hostSeconds ->
            dispatch_async(dispatch_get_main_queue()) { observation.record(binding, hostSeconds) }
        }
        return drawable
    }
}

private class MirMetalRasterView(private val unavailable: () -> Unit) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val metal = MirPresentationMetalLayer().apply { presentsWithTransaction = true }
    private val raster = MirIosBgfxRaster(metal)
    private val cache = MirSlotCache()
    private val scope = CoroutineScope(Dispatchers.Main)
    private var retry: Job? = null
    private var pendingFrame: MirGraphicsFrame? = null
    private var submitted: MirGraphicsFrame? = null
    private var capture: MapPresentationCapture? = null
    private var started = false
    private val sessionState = MirSurfaceSession()
    private var disposed = false
    private var active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
    private val notifications = NSNotificationCenter.defaultCenter
    private val pause = notifications.addObserverForName(
        UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue,
    ) {
        active = false
        stopSurface()
    }
    private val resume = notifications.addObserverForName(
        UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue,
    ) {
        active = true
        setNeedsLayout()
    }

    init {
        userInteractionEnabled = false
        clipsToBounds = true
        layer.addSublayer(metal)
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
        if (disposed || capture === next) return
        capture?.breakSubmissionSeries()
        capture = next
        if (started) metal.observation.bind(next)
    }

    fun update(session: Long?, frame: MirGraphicsFrame?) {
        if (disposed) return
        when (sessionState.update(session, frame, pendingFrame, submitted)) {
            MirSurfaceUpdate.Ignore -> Unit
            MirSurfaceUpdate.Clear -> {
                releaseConfirmation()
                retry?.cancel()
                retry = null
                val clear = started && pendingFrame != null
                pendingFrame = null
                submitted = null
                capture?.breakSubmissionSeries()
                metal.observation.bind(null)
                if (clear && !raster.submit(emptyList())) stopSurface(failed = true)
            }
            MirSurfaceUpdate.Render -> {
                pendingFrame = frame
                setNeedsLayout()
            }
        }
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window == null) {
            stopSurface()
            sessionState.cancelFailureReport()
        } else setNeedsLayout()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        if (!sessionState.canRender || disposed) return
        val scale = window?.screen?.scale
        if (!active || scale == null || CGRectIsEmpty(bounds)) {
            stopSurface()
            return
        }
        val frame = pendingFrame ?: return
        if (frame.width <= 0 || frame.height <= 0) {
            stopSurface()
            return
        }
        if (retry != null) return
        metal.observation.bind(capture)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            metal.contentsScale = scale
            metal.frame = bounds
            if (frame !== submitted) {
                val previous = submitted
                if (previous == null || previous.width != frame.width || previous.height != frame.height) {
                    metal.drawableSize = CGSizeMake(frame.width.toDouble(), frame.height.toDouble())
                }
                if (!started) {
                    when (val result = graphicsHost.start(raster, frame.width, frame.height)) {
                        is MirSurfaceStart.Started -> {
                            sessionState.acquired()
                            started = true
                        }
                        is MirSurfaceStart.Busy -> {
                            if (!sessionState.allowRetry(result)) return stopSurface(failed = true)
                            retry = graphicsHost.availability.retry(scope, result) {
                                retry = null
                                setNeedsLayout()
                            }
                            return
                        }
                        MirSurfaceStart.Failed -> return stopSurface(failed = true)
                    }
                }
                val source = preview?.admit(frame, cache)
                val staged = source.submitPreview(frame, cache, ::render) ?: return stopSurface(failed = true)
                confirmed = frames.confirm(frame, staged, source?.takeIf { it.staged.frame === staged }?.handle, inspection.active.value)
                val more = source.canRefine(cache, frame, staged)
                capture?.recordSubmission(more = more)
                submitted = if (more) staged else frame
                // UIKit can coalesce a layout request made during the current pass.
                if (more) dispatch_async(dispatch_get_main_queue()) {
                    if (!disposed && pendingFrame === frame && submitted === staged) setNeedsLayout()
                }
            }
        } finally {
            CATransaction.commit()
        }
    }

    fun dispose() {
        disposed = true
        scope.cancel()
        notifications.removeObserver(pause)
        notifications.removeObserver(resume)
        stopSurface()
        capture = null
        sessionState.cancelFailureReport()
        pendingFrame = null
        metal.removeFromSuperlayer()
    }

    private fun render(frame: MirGraphicsFrame, composed: bes.max.mir.graphics.ComposedFrame?): Boolean {
        if (!raster.resize(frame.width, frame.height)) return false
        val timed = if (inspection.active.value) kotlin.time.TimeSource.Monotonic.markNow() else null
        raster.indexedSplit(inspection.path.value == MapVectorPath.Split)
        val rendered = cache.render(frame, upload = { slot, pixels ->
            capture.measureUpload(pixels.rgba.size) {
                raster.upload(slot, pixels.width, pixels.height, pixels.rgba)
            }.also { ok ->
                if (ok) pixels.indexed?.let { raster.indexedUpload(slot, it) }
            }
        }, submit = { slots ->
            if (composed == null) raster.submit(slots, MirFrameGeometry(frame.draws), cache.atlasSlots)
            else raster.submitComposed(slots, composed, cache.atlasSlots)
        })
        if (rendered && timed != null) inspection.submitted(frame, timed.elapsedNow().inWholeNanoseconds, raster.indexedStats(), capture)
        return rendered
    }

    private fun stopSurface(failed: Boolean = false) {
        releaseConfirmation()
        metal.observation.bind(null)
        retry?.cancel()
        retry = null
        val stopped = graphicsHost.stop(raster, failed)
        started = false
        submitted = null
        capture?.breakSubmissionSeries()
        cache.reset()
        if (failed || !stopped) reportUnavailable()
    }

    private fun reportUnavailable() {
        if (disposed) return
        val report = sessionState.fail(unavailable) ?: return
        pendingFrame = null
        // A fallback can replace this composable, so wait for the UIKit callback to return.
        dispatch_async(dispatch_get_main_queue()) { report() }
    }
}

private val graphicsHost by lazy {
    MirIosGraphicsHost(
        MirIosRecovery("${NSHomeDirectory()}/Library", NSProcessInfo.processInfo.arguments.filterIsInstance<String>()),
        MirIosBgfxRaster::start,
        MirIosBgfxRaster::stop,
    )
}

internal class MirIosGraphicsHost<T : Any>(
    private val recovery: MirIosRecovery,
    private val startNative: (T, Int, Int, String, String) -> MirIosBgfxRaster.Start,
    private val stopNative: (T) -> Boolean,
) {
    val availability = MirSurfaceAvailability()
    private var owner: T? = null
    private var pendingStop = false
    private var failed = false

    fun start(raster: T, width: Int, height: Int): MirSurfaceStart<Unit> {
        owner?.let {
            if (!pendingStop) return MirSurfaceStart.Busy(waitForOwner = true)
            if (!finishStop(it)) return MirSurfaceStart.Busy(waitForOwner = false)
        }
        val token = recovery.beginAttempt() ?: return MirSurfaceStart.Failed
        return when (startNative(raster, width, height, recovery.fatalPath, token)) {
            MirIosBgfxRaster.Start.Started -> {
                platform.Foundation.NSLog("MirGraphics implementation=Bgfx backend=Metal")
                owner = raster
                MirSurfaceStart.Started(Unit)
            }
            MirIosBgfxRaster.Start.Busy -> {
                recovery.finishAttempt(failed = false)
                MirSurfaceStart.Busy(waitForOwner = false)
            }
            MirIosBgfxRaster.Start.Failed -> {
                recovery.finishAttempt(failed = true)
                MirSurfaceStart.Failed
            }
        }
    }

    fun stop(raster: T, failed: Boolean): Boolean {
        if (owner != raster) return true
        this.failed = this.failed || failed
        pendingStop = true
        val stopped = finishStop(raster)
        availability.notifyStopAttempt()
        return stopped
    }

    private fun finishStop(raster: T): Boolean {
        if (!stopNative(raster)) return false
        recovery.finishAttempt(this.failed)
        owner = null
        pendingStop = false
        this.failed = false
        return true
    }
}
