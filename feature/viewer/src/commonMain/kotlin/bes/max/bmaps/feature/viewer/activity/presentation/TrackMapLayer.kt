/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.mapengine.overlay.MapPath
import androidx.compose.ui.graphics.Color
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.activity.model.PositionMeasurement
import bes.max.bmaps.domain.activity.model.TelemetrySample
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.abs

internal class TrackPathBuffer {
    private val segments = linkedMapOf<String, MutableList<TrackCoordinate>>()
    private var lastId: String? = null
    fun add(sample: TelemetrySample) {
        if (sample.id == lastId) return
        val coordinate = (sample.measurement as? PositionMeasurement)?.coordinate ?: return
        val segment = sample.pathSegmentId ?: return
        lastId = sample.id
        segments.getOrPut(segment) { mutableListOf() }.add(TrackCoordinate(coordinate.latitude, coordinate.longitude))
        while (segments.size > 2000) segments.remove(segments.keys.first())
        if (segments.values.sumOf { it.size } > 20_000) segments.values.forEach { points ->
            if (points.size > 2) {
                val retained = points.filterIndexed { index, _ -> index == 0 || index == points.lastIndex || index % 2 == 0 }
                points.clear(); points.addAll(retained)
            }
        }
    }
    fun snapshot() = segments.map { (id, points) -> TrackLine(id, points.toImmutableList()) }.toImmutableList()
}

internal object TrackMapLayer {
    fun paths(state: TrackState, pyramid: TilePyramid?): List<MapPath> {
        if (pyramid == null) return emptyList()
        return buildList {
            if (state.preparing || state.correcting) addAll(paths(state.preview, pyramid, "preview", Color(0xFFFFB300)))
            addAll(paths(state.planned, pyramid, "planned", Color(0xFF7986CB)))
            if (state.metrics?.returning == true) addAll(paths(state.guidance, pyramid, "guidance", Color(0xFFFFB300)))
            addAll(paths(state.recorded, pyramid, "recorded", Color(0xFF00A878)))
            if (state.preparing || state.correcting) addAll(paths(state.selectedSection, pyramid, "selected", Color(0xFFE53935)))
        }
    }
    fun objectPaths(lines: List<TrackLine>, pyramid: TilePyramid?): List<MapPath> =
        if (pyramid == null) emptyList() else paths(lines, pyramid, "object-route", Color(0xFFE53935)).map { it.copy(clickable = true) }

    class Part(val path: MapPath, val values: DoubleArray)

    fun measured(lines: List<TrackLine>, pyramid: TilePyramid, values: Map<String, DoubleArray>) = buildList {
        collect(lines, pyramid, "recorded", Color(0xFF00A878), values) { path, channel ->
            add(Part(path.copy(clickable = true), checkNotNull(channel)))
        }
    }

    private fun paths(lines: List<TrackLine>, pyramid: TilePyramid, prefix: String, color: Color): List<MapPath> =
        buildList { collect(lines, pyramid, prefix, color, null) { path, _ -> add(path) } }

    private fun collect(lines: List<TrackLine>, pyramid: TilePyramid, prefix: String, color: Color,
        channels: Map<String, DoubleArray>?, emit: (MapPath, DoubleArray?) -> Unit) {
        lines.forEach { line ->
            val values = channels?.let { source ->
                source[line.id]?.takeIf { it.size == line.points.size || it.size == 2 * line.points.lastIndex } ?: DoubleArray(line.points.size) { Double.NaN }
            }
            var part = 0
            var points = mutableListOf<MapPoint>()
            val samples = values?.let { mutableListOf<Double>() }
            fun flush() {
                if (points.size >= 2) {
                    val path = MapPath("track:$prefix:${line.id}:${part++}", points, color,
                        zIndex = if (prefix == "selected") 7f else 5f, clickable = false)
                    emit(path, samples?.toDoubleArray())
                }
                points = mutableListOf()
                samples?.clear()
            }
            for (i in 0 until line.points.lastIndex) {
                val a = line.points[i]
                val b = line.points[i + 1]
                val start = project(a, pyramid)
                val end = project(b, pyramid)
                val clipped = if (start != null && end != null && abs(a.longitude - b.longitude) <= 180) clip(start, end) else null
                if (clipped == null) {
                    flush()
                    continue
                }
                fun value(t: Double): Double {
                    val channel = checkNotNull(values)
                    val index = if (channel.size == line.points.size) i else 2 * i
                    return when (t) {
                        .0 -> channel[index]
                        1.0 -> channel[index + 1]
                        else -> channel[index] * (1 - t) + channel[index + 1] * t
                    }
                }
                if (points.lastOrNull() != clipped.first || clipped.from > 0) {
                    flush()
                    points.add(clipped.first)
                    samples?.add(value(clipped.from))
                } else if (samples != null && samples.last().toBits() != value(clipped.from).toBits()) {
                    points.add(clipped.first)
                    samples.add(value(clipped.from))
                }
                points.add(clipped.second)
                samples?.add(value(clipped.to))
                if (clipped.to < 1) flush()
            }
            flush()
        }
    }

    private fun project(coordinate: TrackCoordinate, pyramid: TilePyramid): MapPoint? {
        if (pyramid.levels.min > 52) return null
        val world = WebMercator.normalized(GeographicCoordinate(coordinate.latitude, coordinate.longitude)) ?: return null
        val count = (1L shl pyramid.levels.min).toDouble()
        return MapPoint((world.x * count - pyramid.originColumn) / pyramid.columns,
            (world.y * count - pyramid.originRow) / pyramid.rows)
    }
    private class Cut(val first: MapPoint, val second: MapPoint, val from: Double, val to: Double)

    private fun clip(a: MapPoint, b: MapPoint): Cut? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        var from = 0.0
        var to = 1.0
        fun boundary(p: Double, q: Double): Boolean {
            if (p == 0.0) return q >= 0.0
            val t = q / p
            if (p < 0) { if (t > to) return false; from = maxOf(from, t) }
            else { if (t < from) return false; to = minOf(to, t) }
            return true
        }
        if (!boundary(-dx, a.x) || !boundary(dx, 1 - a.x) || !boundary(-dy, a.y) || !boundary(dy, 1 - a.y)) return null
        if (from >= to || a == b) return null
        fun point(t: Double) = MapPoint((a.x + t * dx).coerceIn(0.0, 1.0), (a.y + t * dy).coerceIn(0.0, 1.0))
        return Cut(if (from == .0) a else point(from), if (to == 1.0) b else point(to), from, to)
    }
}
