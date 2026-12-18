/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.mir.sample

import platform.Metal.MTLDrawableProtocol
import platform.Foundation.NSLog

internal actual fun recordPresentation(drawable: MTLDrawableProtocol, frame: MetalFrame) {
    drawable.addPresentedHandler { shown ->
        val log = frame.presentationLog(shown?.presentedTime() ?: 0.0)
        if (log != null) NSLog(log)
    }
}
