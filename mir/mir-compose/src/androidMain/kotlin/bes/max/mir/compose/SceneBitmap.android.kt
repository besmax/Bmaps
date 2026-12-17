/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.compose

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import bes.max.mir.SceneImage

internal actual fun SceneImage.toSceneBitmap(): ImageBitmap =
    Bitmap.createBitmap(copyRgba().toArgbPixels(), width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
