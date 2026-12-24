/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.mir.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import bes.max.mir.*
import bes.max.mir.graphics.*
import kotlin.math.roundToInt
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.*

@Composable
internal actual fun NativeTileWindow(modifier: Modifier, change: (SurfaceTarget?) -> Unit) {
    UIKitView(factory = { MetalWindow(change) }, modifier = modifier, update = {},
        properties = UIKitInteropProperties(interactionMode = null), onRelease = { it.dispose() })
}

private class MetalWindow(private val change: (SurfaceTarget?) -> Unit) :
    UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val metal = CAMetalLayer().apply { presentsWithTransaction = true }
    private var size: Pair<Int, Int>? = null
    private var active = UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive
    private val notifications = NSNotificationCenter.defaultCenter
    private val pause = notifications.addObserverForName(
        UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue,
    ) { active = false; detach() }
    private val resume = notifications.addObserverForName(
        UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue,
    ) { active = true; setNeedsLayout() }

    init {
        userInteractionEnabled = false
        clipsToBounds = true
        layer.addSublayer(metal)
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window == null) detach() else setNeedsLayout()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val scale = window?.screen?.scale ?: return detach()
        if (!active || CGRectIsEmpty(bounds)) return detach()
        val width = (CGRectGetWidth(bounds) * scale).roundToInt()
        val height = (CGRectGetHeight(bounds) * scale).roundToInt()
        if (width !in 1..65535 || height !in 1..65535) return detach()
        val next = width to height
        if (next == size) return
        detach()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        metal.contentsScale = scale
        metal.frame = bounds
        metal.drawableSize = CGSizeMake(width.toDouble(), height.toDouble())
        CATransaction.commit()
        size = next
        change(SurfaceTarget(width, height, MetalTiles(MirIosBgfxRaster(metal), width, height)))
    }

    private fun detach() {
        if (size != null) change(null)
        size = null
    }

    fun dispose() {
        active = false
        notifications.removeObserver(pause)
        notifications.removeObserver(resume)
        detach()
    }
}

private class MetalTiles(val raster: MirIosBgfxRaster, val width: Int, val height: Int) : SurfaceDevice {
    private val build = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion")
        ?.toString()?.filter { it.isDigit() || it == '.' } ?: "unknown"

    override fun start(): MirError? = when (raster.start(width, height,
        NSHomeDirectory() + "/Library/Caches/mir-tile-$build-fatal", "metal")) {
        MirIosBgfxRaster.Start.Started -> null
        MirIosBgfxRaster.Start.Busy -> MirError.Busy
        MirIosBgfxRaster.Start.Failed -> MirError.DriverFailure
    }

    override fun stop() = raster.stop()
    override fun upload(slot: Int, image: TextureImage) =
        raster.upload(slot, image.width, image.height, image.rgba)
    override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) =
        raster.submit(slots, object : MirIosRasterGeometry {
            override val size = frame.draws.size
            override fun xy(index: Int) = frame.draws[index].xy
            override fun opacity(index: Int) = frame.draws[index].opacity
            override fun uv(index: Int) = frame.draws[index].uv
        }, atlas)
}
