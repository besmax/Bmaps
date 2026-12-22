/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import bes.max.bmaps.core.mapengine.TileKey
import bes.max.bmaps.core.mapengine.TileReadFailure
import bes.max.bmaps.core.mapengine.TileReadResult
import bes.max.bmaps.core.mapengine.TileSource
import bes.max.bmaps.core.mapengine.isValidXyz
import bes.max.bmaps.core.mapengine.vector.DENSE_TILE_BYTES
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class VectorDetail(val factor: Int = 1, val x: Int = 0, val y: Int = 0) {
    init {
        require(factor in setOf(1, 2, 4, 8) && x in 0 until factor && y in 0 until factor)
    }
}

/** Address a finer display grid without requesting nonexistent source levels. */
class VectorDetailSource(private val source: TileSource, internal val maximum: Int) : TileSource {
    private val slots = List(4) { Slot() }
    private val closed = MutableStateFlow(false)

    init { require(maximum in 0..49) }

    override suspend fun read(key: TileKey): TileReadResult {
        if (closed.value) return TileReadResult.Failed(TileReadFailure.CLOSED)
        if (!key.isValidXyz() || key.level > maximum + EXTRA_LEVELS) {
            return TileReadResult.Failed(TileReadFailure.INVALID_REQUEST)
        }
        if (key.level < maximum) return validated(source.read(key))
        val factor = 1 shl (key.level - maximum)
        val parent = TileKey(maximum, key.column / factor, key.row / factor)
        val slot = slots[(parent.column % 2 + 2 * (parent.row % 2)).toInt()]
        return slot.lock.withLock {
            if (closed.value) return@withLock TileReadResult.Failed(TileReadFailure.CLOSED)
            val result = slot.tile?.takeIf { slot.key == parent } ?: validated(source.read(parent))
            if (result !is TileReadResult.Vector) return@withLock result

            slot.key = parent
            slot.tile = result
            result.copy(detail = VectorDetail(factor, (key.column % factor).toInt(), (key.row % factor).toInt()))
        }
    }

    private fun validated(result: TileReadResult): TileReadResult = when {
        result is TileReadResult.Available || result is TileReadResult.Vector && !result.dense ->
            TileReadResult.Failed(TileReadFailure.UNSUPPORTED_CONTENT)
        result is TileReadResult.Vector && result.bytes.size > DENSE_TILE_BYTES ->
            TileReadResult.Failed(TileReadFailure.RESPONSE_TOO_LARGE)
        else -> result
    }

    override suspend fun close() {
        if (closed.compareAndSet(false, true)) source.close()
    }

    private class Slot {
        val lock = Mutex()
        var key: TileKey? = null
        var tile: TileReadResult.Vector? = null
    }

    companion object {
        const val EXTRA_LEVELS = 3
    }
}
