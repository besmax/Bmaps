/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.sample

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import bes.max.mir.SurfaceToken
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillResignActiveNotification
import platform.UIKit.UIView

@Composable
fun ProbeSurface(alternate: Boolean, frame: ProbeFrame, modifier: Modifier) {
    MetalSurface(alternate, frame, modifier, surface = null)
}

@Composable
internal fun MetalSurface(alternate: Boolean, frame: ProbeFrame, modifier: Modifier, surface: SampleSurface?) {
    key(surface) {
        UIKitView(
            factory = { ProbeView(surface) },
            modifier = modifier,
            properties = UIKitInteropProperties(interactionMode = null),
            update = { it.update(alternate, frame) },
            onRelease = { it.dispose() },
        )
    }
}

private class ProbeView(surface: SampleSurface?) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    // The view owns the layer. The producer owns drawable acquisition and submission.
    private var producer: MetalProducer? = MetalProducer()
    private val token = object : SurfaceToken {}
    private val probe = MetalProbe(
        onDrawableSizeChanged = { width, height ->
            if (width == 0) {
                surface?.unavailable(token)
            } else {
                // The drawable and Mir viewport use the same physical pixel size.
                producer?.layer?.drawableSize = CGSizeMake(width.toDouble(), height.toDouble())
                surface?.available(token, width, height)
            }
        },
        currentFrame = surface?.let { active -> { active.currentFrame(token) } },
        draw = { producer?.draw(it) == true },
    )
    private var active = UIApplication.sharedApplication.applicationState ==
        UIApplicationState.UIApplicationStateActive
    private val notifications = NSNotificationCenter.defaultCenter
    private val pause = notifications.addObserverForName(
        UIApplicationWillResignActiveNotification, null, NSOperationQueue.mainQueue,
    ) {
        active = false
        resize()
    }
    private val resume = notifications.addObserverForName(
        UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue,
    ) {
        active = true
        resize()
    }

    init {
        // UIKit clips the Metal sublayer to the view bounds while Compose handles gestures.
        userInteractionEnabled = false
        clipsToBounds = true
        layer.addSublayer(requireNotNull(producer).layer)
    }

    fun update(alternate: Boolean, frame: ProbeFrame) {
        probe.update(alternate, frame.takeUnless { it === DetachedFrame })
    }

    override fun didMoveToWindow() {
        super.didMoveToWindow()
        resize()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        resize()
    }

    private fun resize() {
        val metal = producer?.layer ?: return
        val scale = window?.screen?.scale
        if (!active || scale == null) {
            probe.layout(0.0, 0.0, 1.0, active = false)
            return
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        try {
            metal.contentsScale = scale
            metal.frame = bounds
            bounds.useContents { probe.layout(size.width, size.height, scale, active = true) }
        } finally {
            CATransaction.commit()
        }
    }

    fun dispose() {
        notifications.removeObserver(pause)
        notifications.removeObserver(resume)
        probe.dispose()
        producer?.layer?.removeFromSuperlayer()
        producer = null
    }
}
