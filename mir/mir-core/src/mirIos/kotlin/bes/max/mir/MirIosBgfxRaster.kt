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
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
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

/** Geometry is borrowed only while the matching slot array is submitted on the main thread. */
interface MirIosRasterGeometry {
    val size: Int
    fun xy(index: Int): FloatArray
    fun opacity(index: Int): Float
}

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

    private var storage = IntArray(0)
    private var initialized = 0

    fun submit(draws: List<MirIosRasterQuad>, atlasSlots: Long = 0L): Boolean =
        submit(draws.size, atlasSlots, { draws[it].slot }, { draws[it].xy }, { draws[it].opacity })

    fun submit(slots: IntArray, geometry: MirIosRasterGeometry, atlasSlots: Long): Boolean {
        if (slots.size != geometry.size) return false
        return submit(slots.size, atlasSlots, { slots[it] }, { geometry.xy(it) }, { geometry.opacity(it) })
    }

    private inline fun submit(
        count: Int, atlasSlots: Long, slotAt: (Int) -> Int, xyAt: (Int) -> FloatArray, opacityAt: (Int) -> Float,
    ): Boolean {
        if (owner == 0uL || !NSThread.isMainThread) return false
        if (count == 0) return submitQuads(null, 0, atlasSlots)
        // The C struct contains only 32-bit words and a trailing byte. Use the generated stride including padding.
        val words = (count * sizeOf<mir_raster_quad>() + Int.SIZE_BYTES - 1) / Int.SIZE_BYTES
        if (words > Int.MAX_VALUE) return false
        if (storage.size < words) {
            storage = IntArray(words.toInt())
            initialized = 0
        }
        return storage.usePinned { pinned ->
            val quads = pinned.addressOf(0).reinterpret<mir_raster_quad>()
            for (index in 0 until count) {
                val slot = slotAt(index)
                val opacity = opacityAt(index)
                val xy = xyAt(index)
                if (slot < 0 || opacity !in 0f..1f || xy.size != 8) return false
                val quad = quads[index]
                quad.slot = slot.toUInt()
                quad.opacity = (opacity * UByte.MAX_VALUE.toInt()).roundToInt().toUByte()
                val target = quad.xy
                for (axis in xy.indices) {
                    if (!xy[axis].isFinite()) return false
                    target[axis] = xy[axis]
                }
                if (index >= initialized) {
                    val uv = quad.uv
                    for (axis in fullTextureUv.indices) uv[axis] = fullTextureUv[axis]
                }
            }
            initialized = maxOf(initialized, count)
            submitQuads(quads, count, atlasSlots)
        }
    }

    private fun submitQuads(quads: CPointer<mir_raster_quad>?, count: Int, atlasSlots: Long): Boolean = memScoped {
        val plan = alloc<mir_bgfx_plan>()
        memset(plan.ptr, 0, sizeOf<mir_bgfx_plan>().toULong())
        plan.generation = generation
        plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION.toUInt()
        plan.camera.pixels_per_unit = 1.0
        plan.clip.width = width
        plan.clip.height = height

        mir_bgfx_raster_atlas_frame(owner, plan.ptr, quads, count.toULong(), atlasSlots.toULong()) == 0
    }

    fun stop(): Boolean {
        if (owner == 0uL) return true
        if (!NSThread.isMainThread || mir_bgfx_stop(owner) != 0) return false
        owner = 0uL
        storage = IntArray(0)
        initialized = 0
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
