/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.TimeSource

data class TileProfile(
    val dispatched: Long = 0,
    val retries: Long = 0,
    val queueNanos: Long = 0,
    val cacheHits: Long = 0,
    val inspectionHits: Long = 0,
    val sourceReads: Long = 0,
    val activeReads: Int = 0,
    val peakReads: Int = 0,
    val sourceNanos: Long = 0,
    val prepared: Long = 0,
    val preparationNanos: Long = 0,
    val available: Long = 0,
    val missing: Long = 0,
    val failed: Long = 0,
    val cancelled: Long = 0,
)

internal class TileMetrics {
    private val current = MutableStateFlow<TileProfile?>(TileProfile())
    private var frozen: TileProfile? = null

    fun snapshot() = current.value ?: checkNotNull(frozen)

    fun stop() {
        while (true) {
            val value = current.value ?: return
            frozen = value
            if (current.compareAndSet(value, null)) return
        }
    }

    private inline fun record(change: TileProfile.() -> TileProfile) {
        current.update { it?.change() }
    }

    fun dispatched(nanos: Long, retry: Boolean) = record {
        copy(dispatched = dispatched + 1, queueNanos = queueNanos + nanos, retries = if (retry) retries + 1 else retries)
    }

    fun reused(count: Int) = record { copy(cacheHits = cacheHits + count) }
    fun inspectionHit() = record { copy(inspectionHits = inspectionHits + 1) }

    fun readStarted() = record {
        copy(sourceReads = sourceReads + 1, activeReads = activeReads + 1, peakReads = maxOf(peakReads, activeReads + 1))
    }

    fun readFinished(nanos: Long) = record {
        copy(activeReads = activeReads - 1, sourceNanos = sourceNanos + nanos)
    }

    fun prepared(nanos: Long) = record {
        copy(prepared = prepared + 1, preparationNanos = preparationNanos + nanos)
    }

    fun cancelled() = record { copy(cancelled = cancelled + 1) }

    fun completed(outcome: RasterTileBytes) = record {
        when (outcome) {
            RasterTileBytes.Missing -> copy(missing = missing + 1)
            is RasterTileBytes.Failed -> copy(failed = failed + 1)
            else -> copy(available = available + 1)
        }
    }
}

internal inline fun <T> TileMetrics?.measureRead(block: () -> T): T {
    if (this == null) return block()
    readStarted()
    val start = TimeSource.Monotonic.markNow()
    return try { block() } finally { readFinished(start.elapsedNow().inWholeNanoseconds) }
}

internal inline fun <T> TileMetrics?.measurePreparation(block: () -> T): T {
    if (this == null) return block()
    val start = TimeSource.Monotonic.markNow()
    return try { block() } finally { prepared(start.elapsedNow().inWholeNanoseconds) }
}
