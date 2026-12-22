/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.vector

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MirPresentation
import bes.max.bmaps.core.mapengine.diagnostics.CompositionPreview
import bes.max.bmaps.core.mapengine.diagnostics.LabGraphicsPreview
import bes.max.bmaps.core.mapengine.diagnostics.MapGraphicsHandle
import bes.max.bmaps.core.mapengine.diagnostics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.render.MirGraphicsFrame
import kotlinx.coroutines.flow.MutableStateFlow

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
    val acceptedGraphics = MutableStateFlow<MapGraphicsHandle?>(null)
    val preview = MutableStateFlow<LabGraphicsPreview?>(null)
    val paired = MutableStateFlow(false)
    val active = MutableStateFlow(false)
    val path = MutableStateFlow(MapVectorPath.Cpu)
    val hidden = MutableStateFlow(emptySet<String>())
    val categories = MutableStateFlow(setOf("food", "lodging", "transport", "health", "outdoors", "shopping", "culture", "other"))
    val selection = MutableStateFlow<MapVectorFeature?>(null)
    val visibility = MutableStateFlow<VectorVisibility?>(null)
    val stats = MutableStateFlow(MapVectorStats())
    val hit = MutableStateFlow<VectorHit?>(null)
    private val submittedSource = MutableStateFlow<Any?>(null)
    @kotlin.concurrent.Volatile private var displayed: MirGraphicsFrame? = null
    fun wasSubmitted(frame: MirGraphicsFrame) = submittedSource.value === frame.identity

    fun detach(frame: MirGraphicsFrame?) = detachToken(frame?.identity)

    fun detachToken(token: Any?) {
        if (token != null && submittedSource.compareAndSet(token, null)) clearInspection()
    }

    fun confirm(source: MirGraphicsFrame, staged: MirGraphicsFrame, admission: CompositionPreview.Admission? = null) {
        acceptedGraphics.value = admission?.takeIf { it.staged.frame === staged }?.handle
        displayed = staged.takeIf { active.value }
        submittedSource.value = source.identity
    }

    fun clear() {
        submittedSource.value = null
        clearInspection()
    }

    private fun clearInspection() {
        acceptedGraphics.value = null
        displayed = null
        visibility.value = null
        stats.value = MapVectorStats()
        dismiss()
    }

    fun dismiss() {
        selection.value = null
        hit.value = null
    }

    fun tap(scene: MirPresentation, frame: MirGraphicsFrame, point: MapPoint, pois: List<PlacedVectorPoi>): Boolean {
        if (!active.value || !wasSubmitted(frame)) return false
        val current = displayed ?: return false
        val selected = queryDisplayed(scene, current, point, pois, hit.value, acceptedGraphics.value) ?: return false
        hit.value = selected
        val feature = selected.feature
        selection.value = MapVectorFeature(feature.layer, feature.id?.toString(),
            feature.properties.mapValues { (_, value) -> value.value.toString() })
        return true
    }

    fun submitted(frame: MirGraphicsFrame, nanos: Long, values: LongArray?, capture: MapPresentationCapture?) {
        if (!active.value) return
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
        if (enabled && !active.value) hidden.value = hidden.value + "other"
        active.value = enabled
        if (!enabled) {
            path.value = MapVectorPath.Cpu
            hidden.value = emptySet()
            clearInspection()
        }
    }
}
