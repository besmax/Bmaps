/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import bes.max.mir.graphics.ComposedFrame

internal fun interface FrameEffect {
    fun admit(frame: MirGraphicsFrame, cache: MirSlotCache): FrameAdmission?
}

internal class FrameAdmission(
    val original: ComposedFrame,
    val staged: ComposedFrame,
    val handle: MapGraphicsHandle? = null,
    val primary: MirGraphicsFrame? = null,
)

internal inline fun FrameAdmission?.submitPreview(
    frame: MirGraphicsFrame,
    cache: MirSlotCache,
    render: (MirGraphicsFrame, ComposedFrame?) -> Boolean,
): MirGraphicsFrame? {
    if (this != null && render(staged.frame, staged)) return staged.frame
    val base = cache.stageTiles(frame)
    return if (render(base, null)) base else null
}

internal fun FrameAdmission?.canRefine(
    cache: MirSlotCache, frame: MirGraphicsFrame, submitted: MirGraphicsFrame,
): Boolean = when {
    this == null || staged.frame !== submitted -> cache.canAdvance(frame, submitted)
    primary != null -> cache.canAdvance(frame, primary)
    else -> cache.canAdvance(original.frame, submitted)
}
