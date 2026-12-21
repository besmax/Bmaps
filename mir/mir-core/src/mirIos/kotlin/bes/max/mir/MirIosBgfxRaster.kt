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
import bes.max.mir.cinterop.mir_bgfx_composed_frame
import bes.max.mir.cinterop.mir_bgfx_group
import bes.max.mir.graphics.ComposedFrame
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

/**
 * One textured quad for submission to the active Metal surface.
 * @property slot Resident texture slot in 0..63.
 * @property xy Eight finite physical-pixel coordinates, in top-left, top-right, bottom-right,
 * bottom-left order. The viewport origin is at the top left. The array is borrowed for submission.
 * @property opacity Source opacity multiplier from zero to one.
 */
data class MirIosRasterQuad(val slot: Int, val xy: FloatArray, val opacity: Float)

/** Geometry is borrowed only while the matching slot array is submitted on the main thread. */
interface MirIosRasterGeometry {
    /** Number of quads. Must equal the length of the separately submitted slot array. */
    val size: Int
    /** Returns the eight physical-pixel corner coordinates of quad [index], in [MirIosRasterQuad.xy] order. */
    fun xy(index: Int): FloatArray
    /** Returns the opacity multiplier in 0..1 for quad [index] in draw order. */
    fun opacity(index: Int): Float
    /** Optional normalized texture corners in [xy] order, or null for a full image. */
    fun uv(index: Int): FloatArray? = null
}

/**
 * Main-thread bridge for one primary Metal layer.
 * @param layer Host-managed Metal surface. Keep it valid until native stop succeeds.
 */
class MirIosBgfxRaster(private val layer: CAMetalLayer) {
    /** Outcome of attempting to acquire and initialize the native renderer. */
    enum class Start {
        /** The bridge owns the renderer and can accept uploads and frames. */
        Started,

        /** A renderer already holds the process lease. Retry after it stops. */
        Busy,

        /** Initialization or validation failed. This bridge did not acquire an active surface. */
        Failed,
    }

    private var owner = 0uL
    private var generation = 0uL
    private var width = 0
    private var height = 0

    /**
     * On the main thread, acquires the native renderer for a [width] by [height] surface in physical
     * pixels. Dimensions must be in 1..65535. [fatalPath] is a private absolute path to a missing or
     * empty file for native fatal evidence. [token] is 1..128 printable, non-space ASCII bytes
     * written on a reported fatal error. Consume previous evidence before starting.
     */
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

    /**
     * Updates the active surface to [width] by [height] physical pixels on the main thread.
     * Both dimensions must be in 1..65535. Returns false if validation or the native resize fails.
     */
    fun resize(width: Int, height: Int): Boolean = memScoped {
        if (owner == 0uL || !NSThread.isMainThread || !validSize(width, height)) return false
        if (width == this@MirIosBgfxRaster.width && height == this@MirIosBgfxRaster.height) return true
        val next = alloc<ULongVar>()
        if (mir_bgfx_resize(owner, generation, width, height, next.ptr) != 0) return false
        updateSize(next.value, width, height)
        true
    }

    /** Attach optional geometry to a texture just uploaded on the same thread. */
    fun indexedUpload(slot: Int, bytes: ByteArray): Boolean {
        if (!NSThread.isMainThread || owner == 0uL || slot !in 0..63 || bytes.size !in 1..1048576) return false
        return bytes.usePinned {
            bes.max.mir.cinterop.mir_bgfx_indexed_upload(
                owner, generation, slot.toUInt(), it.addressOf(0).reinterpret(), bytes.size.toULong(),
            ) == 0
        }
    }

    /** Compare CPU and indexed drawing in the left and right halves of the same view. */
    fun indexedSplit(enabled: Boolean): Boolean = NSThread.isMainThread && owner != 0uL &&
        bes.max.mir.cinterop.mir_bgfx_indexed_split(owner, generation, if (enabled) 1 else 0) == 0

    /** Read indexed draws, raster draws, resident bytes and uploaded bytes for the latest frame. */
    fun indexedStats(): LongArray? {
        if (!NSThread.isMainThread || owner == 0uL) return null
        return LongArray(4).takeIf { data ->
            data.usePinned {
                bes.max.mir.cinterop.mir_bgfx_indexed_stats(owner, generation, it.addressOf(0).reinterpret(), 4uL) == 0
            }
        }
    }

    /**
     * Copies tightly packed premultiplied RGBA8 from [rgba] into [slot] on the main thread.
     * [width] and [height] are positive texel dimensions. Slots are in 0..63. The native budget
     * is 8 MiB of uploads between frames. Returns false if the active surface rejects the upload.
     */
    fun upload(slot: Int, width: Int, height: Int, rgba: ByteArray): Boolean {
        if (owner == 0uL || !NSThread.isMainThread || slot < 0 || !validSize(width, height) ||
            rgba.size.toLong() != width.toLong() * height * 4) return false
        return rgba.usePinned { pixels ->
            mir_bgfx_raster_upload(owner, generation, slot.toUInt(), width.toUInt(), height.toUInt(),
                pixels.addressOf(0).reinterpret<UByteVar>(), rgba.size.toULong()) == 0
        }
    }

    private var storage = IntArray(0)

    /**
     * Composites [draws] in list order on the main thread. An empty list clears the surface.
     * Bit i in [atlasSlots] marks slot i as an even-sized 2×2 tile atlas. Zero uses ordinary textures.
     * Returns false on invalid geometry, missing resources or native frame rejection.
     */
    fun submit(draws: List<MirIosRasterQuad>, atlasSlots: Long = 0L): Boolean =
        submit(draws.size, atlasSlots, { draws[it].slot }, { draws[it].xy }, { draws[it].opacity }, { null })

    /**
     * Submits the parallel [slots] and [geometry] in index order on the main thread. The arrays
     * and geometry are borrowed only during this call. [atlasSlots] uses one bit per atlas slot.
     * Returns false for mismatched counts, invalid geometry or native frame rejection.
     */
    fun submit(slots: IntArray, geometry: MirIosRasterGeometry, atlasSlots: Long): Boolean {
        if (slots.size != geometry.size) return false
        return submit(slots.size, atlasSlots, { slots[it] }, { geometry.xy(it) }, { geometry.opacity(it) }, { geometry.uv(it) })
    }

    /**
     * Submits [composition] with [slots] and [atlasSlots] from its staged frame.
     * Returns false on rejection without advancing the frame.
     */
    fun submitComposed(slots: IntArray, composition: ComposedFrame, atlasSlots: Long): Boolean {
        val frame = composition.frame
        val draws = frame.draws
        if (slots.size != draws.size || frame.width != width || frame.height != height) return false
        return submit(slots.size, atlasSlots, { slots[it] }, { draws[it].xy }, { draws[it].opacity },
            { draws[it].uv }, composition.packedGroups())
    }

    private inline fun submit(
        count: Int, atlasSlots: Long, slotAt: (Int) -> Int, xyAt: (Int) -> FloatArray, opacityAt: (Int) -> Float,
        uvAt: (Int) -> FloatArray?, groups: IntArray? = null,
    ): Boolean {
        if (owner == 0uL || !NSThread.isMainThread) return false
        if (count == 0) return submitQuads(null, 0, atlasSlots)
        // The C struct contains only 32-bit words and a trailing byte. Use the generated stride including padding.
        val words = (count * sizeOf<mir_raster_quad>() + Int.SIZE_BYTES - 1) / Int.SIZE_BYTES
        if (words > Int.MAX_VALUE) return false
        if (storage.size < words) {
            storage = IntArray(words.toInt())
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
                val source = uvAt(index) ?: fullTextureUv
                if (source.size != 8) return false
                val uv = quad.uv
                for (axis in source.indices) {
                    if (source[axis] !in 0f..1f) return false
                    uv[axis] = source[axis]
                }
            }
            submitQuads(quads, count, atlasSlots, groups)
        }
    }

    private fun submitQuads(quads: CPointer<mir_raster_quad>?, count: Int, atlasSlots: Long, groups: IntArray? = null): Boolean = memScoped {
        val plan = alloc<mir_bgfx_plan>()
        memset(plan.ptr, 0, sizeOf<mir_bgfx_plan>().toULong())
        plan.generation = generation
        plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION.toUInt()
        plan.camera.pixels_per_unit = 1.0
        plan.clip.width = width
        plan.clip.height = height

        if (groups != null && groups.isNotEmpty()) {
            check(sizeOf<mir_bgfx_group>() == 5L * Int.SIZE_BYTES)
            return@memScoped groups.usePinned {
                mir_bgfx_composed_frame(owner, plan.ptr, quads, count.toULong(), atlasSlots.toULong(),
                    it.addressOf(0).reinterpret(), (groups.size / 5).toULong(), 0) == 0
            }
        }
        mir_bgfx_raster_atlas_frame(owner, plan.ptr, quads, count.toULong(), atlasSlots.toULong()) == 0
    }

    /**
     * Releases the active renderer and clears generation-specific state on success. Call on the
     * main thread. An already stopped bridge returns true. A failed native stop can be retried.
     */
    fun stop(): Boolean {
        if (owner == 0uL) return true
        if (!NSThread.isMainThread || mir_bgfx_stop(owner) != 0) return false
        owner = 0uL
        storage = IntArray(0)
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
