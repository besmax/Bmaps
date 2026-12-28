/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.positionOf
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ElevationMeasurement
import bes.max.bmaps.domain.activity.model.HeartRateMeasurement
import bes.max.bmaps.domain.activity.model.PositionMeasurement
import bes.max.bmaps.domain.activity.model.SpeedMeasurement
import bes.max.bmaps.domain.activity.model.TelemetrySample
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bes.max.bmaps.domain.activity.repository.TelemetryCursor
import bes.max.bmaps.domain.activity.repository.TelemetryQuery
import bmaps.feature.viewer.generated.resources.*
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class ReviewCursor(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReviewState>,
    private val activities: ActivityRepository,
) {
    private var selection: Job? = null

    fun cancel() {
        selection?.cancel()
        selection = null
    }

    fun selectTime(time: Long, sampleId: String?) {
        val current = state.value
        val id = current.activityId ?: return
        if (!scope.isActive || time < 0 || current.loading || current.deleted) return
        cancel()
        val series = current.series.getOrNull(current.selectedSeries)
        val point = series?.points?.firstOrNull { it.id == sampleId && it.time == time }
        val value = point?.let { "${reviewNumber(it.value)} ${series.unit}" }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                resolve(id, time, sampleId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                state.update { it.copy(error = Res.string.history_error) }
            }
        }
        selection = job
        state.update {
            it.copy(
                selectedTime = time,
                selectedPosition = null,
                selectedPositionTime = null,
                selectedValue = value,
                selectedSource = null,
            )
        }
        job.start()
    }

    fun selectMap(pathId: String, point: MapPoint, pyramid: TilePyramid?) {
        if (!scope.isActive || pyramid == null || !point.isValid || !pathId.startsWith("track:recorded:")) return
        val segment = pathId.removePrefix("track:recorded:").substringBeforeLast(':')
        val current = state.value
        if (current.loading || current.deleted) return
        val positions = current.positions
        cancel()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val nearest = withContext(Dispatchers.Default) {
                nearestReviewPoint(positions, segment, point, pyramid)
            }
            ensureActive()
            selection = null
            nearest?.let { selectTime(it.time, it.id) }
        }
        selection = job
        job.start()
    }

    private suspend fun resolve(id: String, time: Long, sampleId: String?) {
        val from = (time - 5000).coerceAtLeast(0)
        val to = if (time > Long.MAX_VALUE - 5000) Long.MAX_VALUE else time + 5000
        var cursor: TelemetryCursor? = null
        var selected: TelemetrySample? = null
        var closest: TelemetrySample? = null
        var distance = Long.MAX_VALUE
        var tied = false
        var count = 0
        do {
            val result = activities.telemetry(id, TelemetryQuery(from, to, cursor, 500))
            currentCoroutineContext().ensureActive()
            val page = result.valueOrThrow()
            count += page.items.size
            if (count > 5000) throw ReviewFailure(ActivityFailure.CapacityExceeded)
            for (sample in page.items) {
                if (sample.id == sampleId && selected == null) selected = sample
                if (sample.measurement !is PositionMeasurement) continue
                val delta = abs(sample.acquiredAt.epochMillis - time)
                if (delta < distance) {
                    closest = sample
                    distance = delta
                    tied = false
                } else if (delta == distance) tied = true
            }
            cursor = page.next
        } while (cursor != null)
        val explicit = selected?.takeIf { it.measurement is PositionMeasurement }
        val nearest = explicit ?: closest.takeUnless { tied }
        val coordinate = (nearest?.measurement as? PositionMeasurement)?.coordinate
        val chosen = selected ?: nearest
        state.update {
            it.copy(
                selectedPosition = coordinate?.let { point -> TrackCoordinate(point.latitude, point.longitude) },
                selectedPositionTime = nearest?.acquiredAt?.epochMillis,
                selectedValue = chosen?.displayValue(),
                selectedSource = chosen?.source?.let { source -> source.provider ?: source.id },
            )
        }
    }

    private fun TelemetrySample.displayValue(): String? = when (val value = measurement) {
        is SpeedMeasurement -> "${reviewNumber(value.metersPerSecond * 3.6)} km/h"
        is HeartRateMeasurement -> "${reviewNumber(value.beatsPerMinute)} bpm"
        is ElevationMeasurement -> "${reviewNumber(value.meters)} m · ${value.verticalReference}"
        else -> null
    }
}

internal fun nearestReviewPoint(
    positions: List<ReviewPoint>, segment: String, tap: MapPoint, pyramid: TilePyramid,
): ReviewPoint? {
    var nearest: ReviewPoint? = null
    var best = Double.POSITIVE_INFINITY
    for (position in positions) {
        if (position.segment != segment) continue
        val coordinate = position.coordinate
        val point = pyramid.positionOf(GeographicCoordinate(coordinate.latitude, coordinate.longitude)) ?: continue
        // Square tile units preserve screen distance ordering at every rotation and zoom.
        val dx = (point.x - tap.x) * pyramid.columns
        val dy = (point.y - tap.y) * pyramid.rows
        val distance = dx * dx + dy * dy
        if (distance < best) {
            nearest = position
            best = distance
        }
    }
    return nearest
}
