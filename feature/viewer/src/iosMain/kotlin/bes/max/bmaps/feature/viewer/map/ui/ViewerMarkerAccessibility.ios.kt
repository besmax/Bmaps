/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.bmaps.feature.viewer.map.ui

import androidx.compose.runtime.*
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsSwitchControlRunning
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIAccessibilitySwitchControlStatusDidChangeNotification
import platform.UIKit.UIAccessibilityVoiceOverStatusDidChangeNotification

private fun assistiveNavigationEnabled() = UIAccessibilityIsVoiceOverRunning() || UIAccessibilityIsSwitchControlRunning()

@Composable
internal actual fun viewerAssistiveNavigation(): Boolean {
    var enabled by remember { mutableStateOf(assistiveNavigationEnabled()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observers = listOf(UIAccessibilityVoiceOverStatusDidChangeNotification, UIAccessibilitySwitchControlStatusDidChangeNotification)
            .map { name ->
                center.addObserverForName(name, null, NSOperationQueue.mainQueue) { enabled = assistiveNavigationEnabled() }
            }
        enabled = assistiveNavigationEnabled()
        onDispose { observers.forEach { center.removeObserver(it) } }
    }
    return enabled
}
