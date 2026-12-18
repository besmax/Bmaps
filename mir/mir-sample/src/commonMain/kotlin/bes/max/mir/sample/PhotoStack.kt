/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class ThumbnailKey(val key: String, val revision: Long, val resolution: Int) {
    init { require(resolution > 0) }
}

data class StackPhoto(val id: String, val thumbnail: ThumbnailKey)

sealed interface PhotoClip {
    object Square : PhotoClip
    object Circle : PhotoClip
    data class Rounded(val radiusPx: Double) : PhotoClip {
        init { require(radiusPx.isFinite() && radiusPx >= 0.0) }
    }
}

/** Caller owns the clock (monotonic milliseconds) and confines mutations to one thread. */
class PhotoStack(private val sidePx: Double, private val durationMs: Long) {
    init {
        require(sidePx.isFinite() && sidePx > 0.0)
        require(durationMs > 0)
    }

    class Slot internal constructor(val photo: StackPhoto)
    data class Pose(val slot: Slot, val x: Double, val y: Double, val degrees: Double)

    private var slots = emptyList<Slot>()
    var selectedId: String? = null
        private set

    /** First three entries in source order, back to front. Visible IDs must be unique. */
    fun replace(photos: Sequence<StackPhoto>) {
        val next = photos.take(3).map { photo ->
            slots.find { it.photo == photo } ?: Slot(photo)
        }.toList()
        require(next.distinctBy { it.photo.id }.size == next.size)
        slots = next
        select(selectedId)
    }

    fun select(id: String?) {
        selectedId = id?.takeIf { slots.any { slot -> slot.photo.id == id } }
    }

    private var startMs = 0L
    private var startProgress = 0.0
    private var target = 0.0

    fun expand(expanded: Boolean, nowMs: Long) {
        val next = if (expanded) 1.0 else 0.0
        if (next == target) return
        startProgress = progress(nowMs)
        startMs = nowMs
        target = next
    }

    private fun progress(nowMs: Long): Double {
        val elapsed = (nowMs.toDouble() - startMs.toDouble()).coerceAtLeast(0.0) / durationMs
        return if (target > startProgress) (startProgress + elapsed).coerceAtMost(target)
        else (startProgress - elapsed).coerceAtLeast(target)
    }

    /** Local pixel centers relative to the anchor. Positive y points down, degrees rotate clockwise. */
    fun frame(nowMs: Long): List<Pose> {
        val t = progress(nowMs)
        return slots.mapIndexed { index, slot ->
            val rank = index - (slots.size - 1) / 2.0
            Pose(
                slot = slot,
                x = rank * sidePx * (0.1 + 0.9 * t),
                y = -sidePx * (0.5 - 0.25 * abs(rank)) * t,
                degrees = rank * (6.0 + 18.0 * t),
            )
        }
    }

    fun pick(x: Double, y: Double, nowMs: Long, clip: PhotoClip): StackPhoto? {
        val half = sidePx / 2
        val radius = when (clip) {
            PhotoClip.Square -> 0.0
            PhotoClip.Circle -> half
            is PhotoClip.Rounded -> clip.radiusPx.coerceAtMost(half)
        }
        return frame(nowMs).lastOrNull { pose ->
            val angle = pose.degrees * PI / 180
            val dx = x - pose.x
            val dy = y - pose.y
            val localX = abs(dx * cos(angle) + dy * sin(angle))
            val localY = abs(dy * cos(angle) - dx * sin(angle))
            val cornerX = (localX - (half - radius)).coerceAtLeast(0.0)
            val cornerY = (localY - (half - radius)).coerceAtLeast(0.0)
            cornerX * cornerX + cornerY * cornerY <= radius * radius
        }?.slot?.photo
    }

    /** Pass the slot captured when requesting this image, including on asynchronous completion. */
    fun <T : Any> resource(slot: Slot, cache: ThumbnailCache<T>, bytes: Long, upload: () -> T): T? {
        if (slot !in slots) return null
        return cache.get(slot.photo.thumbnail, bytes, upload)
    }
}

/** Share on the rendering thread. Byte charges describe resident resource sizes. */
class ThumbnailCache<T : Any>(private val byteBudget: Long) {
    init { require(byteBudget >= 0) }

    private class Entry<T>(val value: T, val bytes: Long)
    private val entries = linkedMapOf<ThumbnailKey, Entry<T>>()
    var bytes = 0L
        private set
    var uploads = 0L
        private set
    var reuses = 0L
        private set

    internal fun get(key: ThumbnailKey, charge: Long, upload: () -> T): T? {
        require(charge > 0)
        val hit = entries.remove(key)
        if (hit != null) {
            entries[key] = hit
            reuses++
            return hit.value
        }
        if (charge > byteBudget) return null
        while (bytes > byteBudget - charge) {
            val oldest = entries.iterator()
            bytes -= oldest.next().value.bytes
            oldest.remove()
        }
        val value = upload()
        entries[key] = Entry(value, charge)
        bytes += charge
        uploads++
        return value
    }
}
