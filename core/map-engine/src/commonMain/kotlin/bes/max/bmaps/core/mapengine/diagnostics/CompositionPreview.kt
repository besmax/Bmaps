/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.diagnostics

import bes.max.bmaps.core.mapengine.render.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.render.MirPixels
import bes.max.bmaps.core.mapengine.render.MirSlotCache
import bes.max.mir.*
import bes.max.mir.graphics.ComposedFrame
import bes.max.mir.graphics.composeOverlays
import kotlin.math.roundToInt

internal interface LabGraphicsPreview {
    fun admit(frame: MirGraphicsFrame, cache: MirSlotCache): CompositionPreview.Admission?
    fun reference(frame: MirGraphicsFrame): MirGraphicsFrame
}

internal class CompositionPreview : LabGraphicsPreview {
    private val size = 240
    private val background = MirPixels(1, 1, byteArrayOf(21, 44, 67, -1))
    private val arrow = VectorIcon(listOf(listOf(
        ScenePoint(.5, .04), ScenePoint(.96, .92), ScenePoint(.5, .72), ScenePoint(.04, .92),
    )))
    private val art = arrow.image(192, 0xffffb433.toInt()).decorate(LayerDecoration(24, 0xcc36eaff.toInt())).image
    private val texture = art.texture()
    private val maskSource = SceneImage(2, 1, byteArrayOf(0,0,0,96, 0,0,0,-1))
    private var placement: Placement? = null
    private val reference by lazy { screenReference(mask(0,0)) }

    private class Placement(val x: Int, val y: Int, val mask: AlphaMask)

    private fun mask(x: Int, y: Int) = AlphaMask(maskSource,
        ScenePoint(x+size*.5, y+size*.5), size*1.5, size*1.5, 25.0)

    class Admission(
        val original: ComposedFrame,
        val staged: ComposedFrame,
        val handle: MapGraphicsHandle? = null,
        val primary: MirGraphicsFrame? = null,
    )

    override fun admit(frame: MirGraphicsFrame, cache: MirSlotCache): Admission? {
        if (frame.draws.size > 9997) return null
        val original = compose(frame)
        val staged = original.stage(cache)
        return if (cache.fits(staged.frame)) Admission(original, staged) else null
    }

    fun compose(frame: MirGraphicsFrame): ComposedFrame {
        val x = (frame.width-size)/2
        val y = (frame.height-size)/2
        val current = placement?.takeIf { it.x == x && it.y == y }
            ?: Placement(x,y,mask(x,y)).also { placement = it }
        val start = frame.draws.size + 1
        val draws = frame.draws + quad(frame, background) + quad(frame, texture)
        val style = LayerComposition(.8, current.mask, LayerBlend.Screen)
        return frame.copy(draws = draws).composeOverlays(listOf(OverlayGroup(start, start+1, style)))
    }

    override fun reference(frame: MirGraphicsFrame) =
        if (frame.draws.size >= 10000) frame else frame.copy(draws = frame.draws + quad(frame, reference))

    private fun quad(frame: MirGraphicsFrame, pixels: MirPixels): MirGraphicsQuad {
        val l = ((frame.width-size)/2).toFloat()
        val t = ((frame.height-size)/2).toFloat()
        val r = l+size
        val b = t+size
        return MirGraphicsQuad(pixels, floatArrayOf(l,t,r,t,r,b,l,b), 1f)
    }

    private fun screenReference(mask: AlphaMask): MirPixels {
        val bytes = ByteArray(size*size*4)
        for (i in 0 until size*size) {
            val coverage = mask.alphaAt(i%size, i/size)/255.0
            for (c in 0..2) {
                val src = (texture.rgba[i*4+c].toInt() and 255)*coverage*.8
                val dst = background.rgba[c].toInt() and 255
                bytes[i*4+c] = (src + dst*(1-src/255)).roundToInt().toByte()
            }
            bytes[i*4+3] = -1
        }
        return MirPixels(size, size, bytes)
    }
}

internal fun SceneImage.texture(): MirPixels {
    val bytes = copyRgba()
    for (i in bytes.indices step 4) {
        val alpha = bytes[i+3].toInt() and 255
        for (j in i..i+2) bytes[j] = (((bytes[j].toInt() and 255)*alpha+127)/255).toByte()
    }
    return MirPixels(width, height, bytes)
}

internal inline fun CompositionPreview.Admission?.submitPreview(
    frame: MirGraphicsFrame,
    cache: MirSlotCache,
    render: (MirGraphicsFrame, ComposedFrame?) -> Boolean,
): MirGraphicsFrame? {
    if (this != null && render(staged.frame, staged)) return staged.frame
    val base = cache.stageTiles(frame)
    return if (render(base, null)) base else null
}

internal fun CompositionPreview.Admission?.canRefine(
    cache: MirSlotCache, frame: MirGraphicsFrame, submitted: MirGraphicsFrame,
): Boolean = when {
    this == null || staged.frame !== submitted -> cache.canAdvance(frame, submitted)
    primary != null -> cache.canAdvance(frame, primary)
    else -> cache.canAdvance(original.frame, submitted)
}
