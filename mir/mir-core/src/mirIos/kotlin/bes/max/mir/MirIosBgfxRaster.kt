/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package bes.max.mir

import bes.max.mir.cinterop.MIR_BGFX_BUSY
import bes.max.mir.cinterop.MIR_BGFX_METAL
import bes.max.mir.cinterop.MIR_BGFX_OK
import bes.max.mir.cinterop.MIR_CAMERA_SNAPSHOT_VERSION
import bes.max.mir.cinterop.mir_bgfx_arm
import bes.max.mir.cinterop.mir_bgfx_plan
import bes.max.mir.cinterop.mir_bgfx_raster_atlas_frame
import bes.max.mir.cinterop.mir_bgfx_raster_upload
import bes.max.mir.cinterop.mir_bgfx_resize
import bes.max.mir.cinterop.mir_bgfx_start
import bes.max.mir.cinterop.mir_bgfx_stop
import bes.max.mir.cinterop.mir_raster_quad
import kotlin.math.roundToInt
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.objcPtr
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSThread
import platform.QuartzCore.CAMetalLayer
import platform.posix.memset

data class MirIosRasterQuad(val slot: Int, val xy: FloatArray, val opacity: Float)

/** Main-thread bridge for one primary Metal layer, retained until native stop succeeds. */
class MirIosBgfxRaster(private val layer: CAMetalLayer) {
    enum class Start { Started, Busy, Failed }

    private var owner = 0uL
    private var generation = 0uL
    private var width = 0
    private var height = 0

    fun start(width: Int, height: Int, fatalPath: String, token: String): Start = memScoped {
        if (owner != 0uL) return Start.Busy
        if (!NSThread.isMainThread || !validSize(width, height)) return Start.Failed
        val window = interpretCPointer<ByteVar>(layer.objcPtr()) ?: return Start.Failed
        val next = alloc<ULongVar>()
        when (mir_bgfx_arm(fatalPath, token).toUInt()) {
            MIR_BGFX_BUSY.toUInt() -> return Start.Busy
            MIR_BGFX_OK.toUInt() -> Unit
            else -> return Start.Failed
        }
        when (mir_bgfx_start(MIR_BGFX_METAL.toInt(), window, width, height, next.ptr).toUInt()) {
            MIR_BGFX_BUSY.toUInt() -> return Start.Busy
            MIR_BGFX_OK.toUInt() -> Unit
            else -> return Start.Failed
        }
        owner = next.value
        updateSize(next.value, width, height)
        Start.Started
    }

    fun resize(width: Int, height: Int): Boolean = memScoped {
        if (owner == 0uL || !NSThread.isMainThread || !validSize(width, height)) return false
        if (width == this@MirIosBgfxRaster.width && height == this@MirIosBgfxRaster.height) return true
        val next = alloc<ULongVar>()
        if (mir_bgfx_resize(owner, generation, width, height, next.ptr) != 0) return false
        updateSize(next.value, width, height)
        true
    }

    fun upload(slot: Int, width: Int, height: Int, rgba: ByteArray): Boolean {
        if (owner == 0uL || !NSThread.isMainThread || slot < 0 || !validSize(width, height) ||
            rgba.size.toLong() != width.toLong() * height * 4) return false
        return rgba.usePinned { pixels ->
            mir_bgfx_raster_upload(owner, generation, slot.toUInt(), width.toUInt(), height.toUInt(),
                pixels.addressOf(0).reinterpret<UByteVar>(), rgba.size.toULong()) == 0
        }
    }

    fun submit(draws: List<MirIosRasterQuad>, atlasSlots: Long = 0L): Boolean = memScoped {
        if (owner == 0uL || !NSThread.isMainThread || draws.any { !it.isValid() }) return false
        val plan = alloc<mir_bgfx_plan>()
        memset(plan.ptr, 0, sizeOf<mir_bgfx_plan>().toULong())
        plan.generation = generation
        plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION.toUInt()
        plan.camera.pixels_per_unit = 1.0
        plan.clip.width = width
        plan.clip.height = height

        val quads = if (draws.isEmpty()) null else allocArray<mir_raster_quad>(draws.size)
        if (quads != null) {
            draws.forEachIndexed { index, draw -> quads[index].write(draw) }
        }
        mir_bgfx_raster_atlas_frame(owner, plan.ptr, quads, draws.size.toULong(), atlasSlots.toULong()) == 0
    }

    fun stop(): Boolean {
        if (owner == 0uL) return true
        if (!NSThread.isMainThread || mir_bgfx_stop(owner) != 0) return false
        owner = 0uL
        updateSize(0uL, 0, 0)
        return true
    }

    private fun updateSize(generation: ULong, width: Int, height: Int) {
        this.generation = generation
        this.width = width
        this.height = height
    }
}

private val fullTextureUv = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)

private fun validSize(width: Int, height: Int): Boolean =
    width in 1..UShort.MAX_VALUE.toInt() && height in 1..UShort.MAX_VALUE.toInt()

private fun MirIosRasterQuad.isValid(): Boolean =
    slot >= 0 && opacity in 0f..1f && xy.size == fullTextureUv.size && xy.all { it.isFinite() }

private fun mir_raster_quad.write(draw: MirIosRasterQuad) {
    slot = draw.slot.toUInt()
    opacity = (draw.opacity * UByte.MAX_VALUE.toInt()).roundToInt().toUByte()
    for (index in fullTextureUv.indices) {
        xy[index] = draw.xy[index]
        uv[index] = fullTextureUv[index]
    }
}
