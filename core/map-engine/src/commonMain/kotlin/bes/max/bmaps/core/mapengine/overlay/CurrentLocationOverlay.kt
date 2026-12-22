/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.WebMercator
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.positionOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*

const val CURRENT_LOCATION_MARKER = "bmaps-current-location"
private val locationColor = Color(0xFF4285F4)
private val startColor = Color(0xFFFFB300)
private val finishColor = Color(0xFF00A878)
private val positionImage by lazy {
    val raster = MarkerRaster(48)
    raster.paint { x, y, index ->
        val distance = hypot(x - 24f, y - 24f)
        raster.framed(index, coverage(distance - 20f), coverage(distance - 14f), locationColor.toArgb())
    }
    raster.finish()
}
private val courseImage by lazy { MapMarkerImage.icon(MapMarkerIcon.ARROW, locationColor) }
private val startCourseImage by lazy { MapMarkerImage.icon(MapMarkerIcon.ARROW, startColor) }
private val startImage by lazy { MapMarkerImage.icon(MapMarkerIcon.FLAG, startColor) }
private val finishImage by lazy { MapMarkerImage.icon(MapMarkerIcon.FLAG, finishColor) }

enum class MapNavigationMarker { START, FINISH }

data class CurrentLocationOverlays(val markers: List<MapMarker> = emptyList(), val paths: List<MapPath> = emptyList())

fun currentLocationOverlays(
    coordinate: GeographicCoordinate?,
    accuracyMeters: Double?,
    pyramid: TilePyramid?,
    label: String,
    native: Boolean = false,
    navigator: Boolean = false,
    courseDegrees: Float? = null,
    density: Float = 1f,
): CurrentLocationOverlays {
    if (coordinate == null || pyramid == null) return CurrentLocationOverlays()
    val center = pyramid.positionOf(coordinate) ?: return CurrentLocationOverlays()
    val base = MapMarker(CURRENT_LOCATION_MARKER, center, "", locationColor, label, MapMarkerAnchor.CENTER, 10f)
    val marker = if (native) {
        val course = if (navigator) heading(courseDegrees) else null
        if (course == null) base.withNativeArtwork(positionImage, 24f, density)
        else base.withNativeArtwork(courseImage, 32f, density, course)
    } else base
    val accuracy = accuracyMeters?.takeIf { it.isFinite() && it > 0 } ?: return CurrentLocationOverlays(listOf(marker))
    val latitude = coordinate.latitude * PI / 180
    val longitude = coordinate.longitude * PI / 180
    val angularRadius = accuracy / WebMercator.EARTH_RADIUS
    val worldCenter = WebMercator.normalized(coordinate) ?: return CurrentLocationOverlays(listOf(marker))
    val side = 2.0.pow(pyramid.levels.min)
    val ring = (0 until 48).mapNotNull { index ->
        val bearing = index * 2 * PI / 48
        val lat = asin((sin(latitude) * cos(angularRadius) + cos(latitude) * sin(angularRadius) * cos(bearing)).coerceIn(-1.0, 1.0))
        val lon = longitude + atan2(sin(bearing) * sin(angularRadius) * cos(latitude), cos(angularRadius) - sin(latitude) * sin(lat))
        val geographic = GeographicCoordinate((lat * 180 / PI).coerceIn(-WebMercator.MAX_LATITUDE, WebMercator.MAX_LATITUDE),
            ((lon * 180 / PI + 540) % 360) - 180)
        WebMercator.normalized(geographic)?.let { world ->
            val delta = world.x - worldCenter.x
            val x = world.x + if (delta > 0.5) -1 else if (delta < -0.5) 1 else 0
            MapPoint((x * side - pyramid.originColumn) / pyramid.columns,
                (world.y * side - pyramid.originRow) / pyramid.rows)
        }
    }
    val clipped = clipLocationRing(ring)
    val paths = if (clipped.size < 3) emptyList() else listOf(MapPath(
        "bmaps-current-location-accuracy", clipped + clipped.first(), locationColor, filled = true, zIndex = 9f, clickable = false,
    ))
    return CurrentLocationOverlays(listOf(marker), paths)
}

/** Adds reusable native endpoint artwork to an existing marker. Heading is clockwise from north. */
fun MapMarker.withNavigationArtwork(
    kind: MapNavigationMarker,
    native: Boolean,
    courseDegrees: Float? = null,
    density: Float = 1f,
): MapMarker {
    if (!native) return this
    val course = if (kind == MapNavigationMarker.START) heading(courseDegrees) else null
    val image = when (kind) {
        MapNavigationMarker.START -> if (course == null) startImage else startCourseImage
        MapNavigationMarker.FINISH -> finishImage
    }
    return withNativeArtwork(image, 44f, density, course ?: 0f)
}

private fun MapMarker.withNativeArtwork(image: MapMarkerImage, sizeDp: Float, density: Float, rotation: Float = 0f): MapMarker {
    val sizePx = (sizeDp * density).takeIf { it in 0.01f..65535f } ?: sizeDp
    return copy(gpu = true, artwork = MapMarkerArtwork(image, sizePx, MapMarkerPose(rotationDegrees = rotation)))
}

private fun heading(degrees: Float?): Float? {
    val value = degrees?.takeIf { it.isFinite() } ?: return null
    val wrapped = value % 360f
    return if (wrapped < 0f) (wrapped + 360f) % 360f else wrapped + 0f
}

private fun clipLocationRing(points: List<MapPoint>): List<MapPoint> {
    var result = points
    for (edge in 0..3) {
        if (result.isEmpty()) break
        fun value(point: MapPoint) = when (edge) { 0 -> point.x; 1 -> 1 - point.x; 2 -> point.y; else -> 1 - point.y }
        val input = result
        result = buildList {
            var previous = input.last()
            for (point in input) {
                val from = value(previous)
                val to = value(point)
                if ((from >= 0) != (to >= 0)) {
                    val fraction = from / (from - to)
                    add(MapPoint(previous.x + (point.x - previous.x) * fraction, previous.y + (point.y - previous.y) * fraction))
                }
                if (to >= 0) add(point)
                previous = point
            }
        }
    }
    return result.map { MapPoint(it.x.coerceIn(0.0, 1.0), it.y.coerceIn(0.0, 1.0)) }
}

@Composable
fun CurrentLocationMarker(label: String, navigator: Boolean = false, courseDegrees: Float? = null) {
    val retained = remember { mutableFloatStateOf(0f) }
    SideEffect { if (courseDegrees != null) retained.floatValue = courseDegrees }
    val heading by animateFloatAsState(courseDegrees ?: retained.floatValue, tween(350))
    Canvas(Modifier.size(if (navigator) 32.dp else 24.dp).semantics { contentDescription = label }) {
        if (navigator && courseDegrees != null) {
            rotate(heading) {
                val arrow = Path().apply {
                    moveTo(size.width * 0.5f, size.height * 0.08f)
                    lineTo(size.width * 0.87f, size.height * 0.88f)
                    lineTo(size.width * 0.5f, size.height * 0.69f)
                    lineTo(size.width * 0.13f, size.height * 0.88f)
                    close()
                }
                drawPath(arrow, Color.White, style = Stroke(3.dp.toPx()))
                drawPath(arrow, locationColor)
            }
        } else {
            drawCircle(Color.White, radius = 10.dp.toPx())
            drawCircle(locationColor, radius = 7.dp.toPx())
        }
    }
}

fun MapCameraSnapshot.scaleAtZoom(level: Int): Double =
    (2.0.pow(level - pyramid.levels.max) / fitScale).coerceIn(minScale, maxScale)
