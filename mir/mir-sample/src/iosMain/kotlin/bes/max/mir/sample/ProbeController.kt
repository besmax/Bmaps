/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import androidx.compose.ui.window.ComposeUIViewController
import bes.max.mir.createMirSession
import platform.Foundation.NSBundle
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIViewController

fun ProbeController(): UIViewController = ComposeUIViewController {
    val args = NSProcessInfo.processInfo.arguments
    if ("probe" in args) {
        val initial = Motion.entries.firstOrNull { it.name in args } ?: Motion.Pan
        ProbeHost("alternate" in args, initial) { alternate, frame, modifier ->
            ProbeSurface(alternate, frame, modifier)
        }
    } else {
        val bundle = NSBundle.mainBundle
        InteractiveSample(
            bundle.localizedStringForKey("exit_sample", null, null),
            bundle.localizedStringForKey("reopen_sample", null, null),
            ::createMirSession,
        ) { frame, modifier, surface ->
            MetalSurface(alternate = false, frame, modifier, surface)
        }
    }
}
