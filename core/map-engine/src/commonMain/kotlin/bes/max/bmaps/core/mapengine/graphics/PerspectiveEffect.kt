/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.graphics

import bes.max.mir.graphics.*

internal class PerspectiveEffect(private val pitch: Int) : FrameEffect {
    override fun admit(frame: MirGraphicsFrame, cache: MirSlotCache): FrameAdmission? =
        admitPerspective(frame, cache, pitch, MapGraphicsMode.Perspective, .5f, .5f)
}

internal fun admitPerspective(
    frame: MirGraphicsFrame,
    cache: MirSlotCache,
    pitch: Int,
    mode: MapGraphicsMode,
    x: Float,
    y: Float,
    terrainFrame: ((PerspectiveView, MirGraphicsFrame) -> Pair<ComposedFrame, TerrainSurface>?)? = null,
): FrameAdmission? {
    if (frame.draws.size > 9997 || mode == MapGraphicsMode.Perspective && pitch == 0) return null
    val view = PerspectiveView(frame.width, frame.height, pitch)
    val staged = cache.stageTiles(frame)
    val background = staged.draws.firstOrNull()?.image?.takeIf {
        frame.rasterStart > 0 && it.width == 1 && it.height == 1 && it.opaque
    }
    val content = if (background == null) staged else staged.copy(
        draws = staged.draws.drop(1), rasterStart = staged.rasterStart-1, rasterEnd = staged.rasterEnd-1,
    )
    if (background != null && content.draws.isEmpty()) return null
    // Staging inserts retained tiles before the original screen overlays.
    val overlays = frame.draws.size - frame.rasterEnd
    val groundEnd = content.draws.size - overlays
    fun present(result: ComposedFrame, surface: TerrainSurface? = null): FrameAdmission? {
        val suffix = if (surface != null) content.draws.drop(groundEnd) else emptyList()
        if (suffix.size > 10000 - result.frame.draws.size) return null
        val rendered = if (background == null && suffix.isEmpty()) result else {
            val rgb = background?.rgba ?: byteArrayOf(0x11,0x22,0x33,-1)
            fun byte(i: Int) = rgb[i].toInt() and 255
            val color = 0xff000000.toInt() or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
            val split = if (surface == null && overlays > 0) groundEnd else null
            if (suffix.isEmpty()) result.withSurfaceBackground(color, split)
            else result.withScreenOverlays(suffix, color)
        }
        if (surface != null && !cache.fits(rendered.frame)) return null
        val handle = MapGraphicsHandle(mode, x, y, frame.width, frame.height, view, surface)
        return FrameAdmission(rendered, rendered, handle, staged)
    }
    if (terrainFrame == null) return present(view.compose(content))
    val ground = if (overlays == 0) content else
        content.copy(draws = content.draws.take(groundEnd), rasterEnd = groundEnd)
    val (rendered, terrain) = terrainFrame(view, ground) ?: return null
    return present(rendered, terrain)
}
