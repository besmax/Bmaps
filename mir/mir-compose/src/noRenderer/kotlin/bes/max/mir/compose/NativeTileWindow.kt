/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import bes.max.mir.MirError
import bes.max.mir.graphics.*

@Composable
internal actual fun NativeTileWindow(modifier: Modifier, change: (SurfaceTarget?) -> Unit) {
    DisposableEffect(change) {
        change(SurfaceTarget(1, 1, Unavailable))
        onDispose { change(null) }
    }
}

private object Unavailable : SurfaceDevice {
    override fun start() = MirError.DriverFailure
    override fun stop() = true
    override fun upload(slot: Int, image: TextureImage) = false
    override fun submit(frame: GraphicsFrame, slots: IntArray, atlas: Long) = false
}
