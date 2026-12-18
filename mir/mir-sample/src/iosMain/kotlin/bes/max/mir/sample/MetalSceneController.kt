/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.sample

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSBundle
import platform.UIKit.UIView
import platform.UIKit.UIViewController

fun MetalSceneController(surface: UIView): UIViewController = ComposeUIViewController {
    var attached by remember { mutableStateOf(true) }
    var inset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color(0xff263949)).safeDrawingPadding()) {
        Row {
            SceneControl(if (attached) "detach_scene" else "attach_scene") { attached = !attached }
            SceneControl("resize_scene") { inset = !inset }
        }
        Box(Modifier.fillMaxSize().padding(if (inset) 40.dp else 0.dp).clipToBounds()) {
            if (attached) MetalScenePane(surface, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun MetalScenePane(surface: UIView, modifier: Modifier) {
    UIKitView(
        factory = { surface },
        modifier = modifier,
        properties = if (surface.userInteractionEnabled) {
            UIKitInteropProperties()
        } else {
            UIKitInteropProperties(interactionMode = null)
        },
    )
}

@Composable
private fun SceneControl(label: String, onClick: () -> Unit) {
    BasicText(
        text = NSBundle.mainBundle.localizedStringForKey(label, null, null),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        style = TextStyle(color = Color.White),
    )
}
