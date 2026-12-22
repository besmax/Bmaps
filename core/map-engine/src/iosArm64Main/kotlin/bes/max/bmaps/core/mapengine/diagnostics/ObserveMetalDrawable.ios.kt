/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.bmaps.core.mapengine.diagnostics

import platform.QuartzCore.CAMetalDrawableProtocol

internal actual fun observeMetalDrawable(drawable: CAMetalDrawableProtocol, onPresented: (Double) -> Unit) {
    drawable.addPresentedHandler { shown -> onPresented(shown?.presentedTime() ?: 0.0) }
}
