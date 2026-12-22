/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import bes.max.mir.SceneImage

internal fun SceneImage.texture(): MirPixels {
    val bytes = copyRgba()
    for (i in bytes.indices step 4) {
        val alpha = bytes[i+3].toInt() and 255
        for (j in i..i+2) bytes[j] = (((bytes[j].toInt() and 255)*alpha+127)/255).toByte()
    }
    return MirPixels(width, height, bytes)
}
