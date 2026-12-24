/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package preview

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.*
import platform.UIKit.*
import platform.darwin.NSObject

@ExportObjCClass("MirPreviewDelegate")
internal class PreviewDelegate : NSObject, UIApplicationDelegateProtocol {
    @OverrideInit constructor() : super()

    private var host: UIWindow? = null

    override fun application(
        application: UIApplication,
        didFinishLaunchingWithOptions: Map<Any?, *>?,
    ): Boolean {
        host = UIWindow(frame = UIScreen.mainScreen.bounds).apply {
            rootViewController = ComposeUIViewController { Preview() }
            makeKeyAndVisible()
        }
        return true
    }
}

/** Launch the independent UIKit and Compose client. */
fun main() {
    UIApplicationMain(0, null, null, "MirPreviewDelegate")
}
