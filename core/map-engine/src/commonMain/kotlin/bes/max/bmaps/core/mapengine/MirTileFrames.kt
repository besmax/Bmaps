/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

private const val FRAME_TILES = 48
private const val FRAME_BYTES = 6 * 1024 * 1024

internal class MirTileFrames(
    private val session: RasterTileSession,
    layers: List<RasterLayer>,
    private val decode: (ByteArray) -> MirPixels?,
    availableLevels: Set<Int>? = null,
) {
    constructor(session: RasterTileSession, layers: List<RasterLayer>, decode: (ByteArray) -> MirPixels?) :
        this(session, layers, decode, null)

    private val layers = layers.filter { it.visible && it.opacity > 0f }
    private val levels = availableLevels?.toSet()
    private val frameLock = Mutex()
    private val reads = Semaphore(4)
    private val cache = linkedMapOf<Address, MirPixels>()
    private var cachedBytes = 0

    suspend fun load(camera: MapCameraSnapshot): MirGraphicsFrame = withContext(Dispatchers.Default) {
        frameLock.withLock {
            val plan = plan(camera)
            val size = camera.pyramid.tileSize
            val images = coroutineScope {
                plan.map { tile ->
                    async {
                        cache[tile.address] ?: reads.withPermit { read(tile.address, size) }
                    }
                }.awaitAll()
            }
            currentCoroutineContext().ensureActive()
            val draws = plan.mapIndexedNotNull { index, tile ->
                images[index]?.let { image ->
                    retain(tile.address, image)
                    MirGraphicsQuad(image, tile.xy, tile.opacity)
                }
            }
            MirGraphicsFrame(camera.layout.width, camera.layout.height, draws)
        }
    }

    private suspend fun read(address: Address, size: Int): MirPixels? {
        val bytes = session.bytes(address.layer, address.row, address.column, address.level) ?: return null
        currentCoroutineContext().ensureActive()
        return decode(bytes)?.takeIf { it.width == size && it.height == size && it.rgba.size == size * size * 4 }
    }

    private fun retain(address: Address, image: MirPixels) {
        if (cache.remove(address) == null) cachedBytes += image.rgba.size
        cache[address] = image
        while (cachedBytes > 2 * FRAME_BYTES || cache.size > 2 * FRAME_TILES) {
            val oldest = cache.entries.iterator()
            cachedBytes -= oldest.next().value.rgba.size
            oldest.remove()
        }
    }

    private fun plan(camera: MapCameraSnapshot): List<Placement> {
        if (layers.isEmpty() || camera.layout.width <= 0 || camera.layout.height <= 0) return emptyList()
        val pyramid = camera.pyramid
        val limit = minOf(FRAME_TILES, FRAME_BYTES / (pyramid.tileSize * pyramid.tileSize * 4)) / layers.size
        if (limit == 0) return emptyList()
        val candidates = (pyramid.levels.max downTo pyramid.levels.min).filter { levels == null || it in levels }
        val ideal = pyramid.levels.max + log2(camera.fitScale) + log2(camera.viewport.scale)
        if (!ideal.isFinite()) return emptyList()
        val preferred = candidates.minByOrNull { abs(it - ideal) } ?: return emptyList()
        val window = camera.visibleWindow
        for (absolute in candidates) {
            if (absolute > preferred) continue
            val level = absolute - pyramid.levels.min
            val factor = 2.0.pow(level)
            val x = axis(window.left, window.right, pyramid.columns * factor, camera.layout.width) ?: continue
            val y = axis(window.top, window.bottom, pyramid.rows * factor, camera.layout.height) ?: continue
            if (x.last - x.first >= limit || y.last - y.first >= limit) continue
            if ((x.last - x.first + 1) * (y.last - y.first + 1) > limit) continue
            return buildList {
                for (layer in layers) for (row in y.first..y.last) for (column in x.first..x.last) {
                    val left = x.pixel(column, 0)
                    val right = x.pixel(column, 1)
                    val top = y.pixel(row, 0)
                    val bottom = y.pixel(row, 1)
                    val xy = floatArrayOf(left, top, right, top, right, bottom, left, bottom)
                    if (xy.all { (it * 2f).isFinite() }) {
                        add(Placement(Address(layer.id, level, row, column), layer.opacity, xy))
                    }
                }
            }
        }
        return emptyList()
    }

    private data class Address(val layer: String, val level: Int, val row: Long, val column: Long)
    private class Placement(val address: Address, val opacity: Float, val xy: FloatArray)

    private class Axis(val first: Long, val last: Long, val offset: Double, val pixelsPerTile: Double) {
        fun pixel(tile: Long, edge: Int) = ((offset + (tile - first) + edge) * pixelsPerTile).toFloat()
    }

    private fun axis(start: Double, end: Double, count: Double, pixels: Int): Axis? {
        if (!start.isFinite() || !end.isFinite() || end <= start || end <= 0.0 || start >= 1.0) return null
        val origin = start * count
        val first = floor(origin.coerceAtLeast(0.0)).toLong()
        val exclusive = ceil(end.coerceAtMost(1.0) * count)
        // 2^63 is a valid exclusive edge but cannot be represented as a Long.
        val last = if (exclusive >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else exclusive.toLong() - 1
        if (last < first) return null
        return Axis(first, last, first.toDouble() - origin, pixels / ((end - start) * count))
    }
}
