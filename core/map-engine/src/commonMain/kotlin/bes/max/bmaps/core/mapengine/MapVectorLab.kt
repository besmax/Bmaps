/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.TimeSource

enum class MapVectorPath { Cpu, Indexed, Split }

data class MapVectorFeature(val layer: String, val id: String?, val attributes: Map<String, String>)

data class MapVectorStats(
    val cpuNanos: Long? = null,
    val gpuNanos: Long? = null,
    val residentBytes: Long? = null,
    val presentIntervalNanos: Long? = null,
    val fallbackTiles: Int? = null,
    val indexedTiles: Int? = null,
    val uploadedBytes: Long? = null,
)

internal class MapVectorLab {
    val active = MutableStateFlow(false)
    val path = MutableStateFlow(MapVectorPath.Cpu)
    val hidden = MutableStateFlow(emptySet<String>())
    val categories = MutableStateFlow(setOf("food", "lodging", "transport", "health", "outdoors", "shopping", "other"))
    val selection = MutableStateFlow<MapVectorFeature?>(null)
    val stats = MutableStateFlow(MapVectorStats())
    private var last = TimeSource.Monotonic.markNow()

    fun submitted(frame: MirGraphicsFrame, nanos: Long, values: LongArray?, capture: MapPresentationCapture?) {
        if (!active.value || last.elapsedNow().inWholeMilliseconds < 250 && stats.value.cpuNanos != null) return
        last = TimeSource.Monotonic.markNow()
        val indexed = values?.get(0)?.toInt()
        val count = frame.draws.subList(frame.rasterStart, frame.rasterEnd).count { draw ->
            path.value != MapVectorPath.Split || (0..6 step 2).any { draw.xy[it] > frame.width * .5f }
        }
        val timing = capture?.snapshot()?.actualPresentation
        stats.value = MapVectorStats(
            cpuNanos = nanos, residentBytes = values?.get(2), uploadedBytes = values?.get(3),
            presentIntervalNanos = timing?.let { (it.p95Millis * 1_000_000).toLong() },
            indexedTiles = indexed,
            fallbackTiles = if (path.value == MapVectorPath.Cpu || indexed == null) null else (count - indexed).coerceAtLeast(0),
        )
    }

    fun inspection(enabled: Boolean) {
        active.value = enabled
        if (!enabled) {
            path.value = MapVectorPath.Cpu
            hidden.value = emptySet()
            selection.value = null
            stats.value = MapVectorStats()
        }
    }
}
