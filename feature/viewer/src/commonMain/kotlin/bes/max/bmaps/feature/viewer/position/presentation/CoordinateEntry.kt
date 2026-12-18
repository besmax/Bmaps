/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.datastore.CoordinateFormat
import bes.max.bmaps.core.mapengine.*

private const val NUMBER = """[0-9]+(?:\.[0-9]+)?"""
private const val SIGN = "[+−-]?"
private const val DEGREES = """[0-9]{1,3}(?:°\s*|\s+)"""
private const val AXIS_SEPARATOR = """(?:\s*[,;]\s*|\s+)"""
private val numbers = Regex(NUMBER)
private val metres = Regex("""X\s+($SIGN$NUMBER)\s*·\s*Y\s+($SIGN$NUMBER)\s+m""")

internal class CoordinateEntry(val system: CoordinateSystemId, val format: CoordinateFormat) {
    val metric = system == CoordinateSystemId.WebMercator
    val supported = metric || system == CoordinateSystemId.Wgs84 ||
        system == CoordinateSystemId.Pulkovo1942 || system == CoordinateSystemId.Pz9011

    private val pattern = when {
        metric -> "$SIGN$NUMBER"
        format == CoordinateFormat.DECIMAL_DEGREES -> "$SIGN$NUMBER°?"
        format == CoordinateFormat.DEGREES_MINUTES -> "$SIGN$DEGREES$NUMBER[′']?"
        else -> """$SIGN$DEGREES[0-9]{1,2}(?:[′']\s*|\s+)$NUMBER[″"]?"""
    }
    private val axis = Regex(pattern)
    private val pair = Regex("($pattern)$AXIS_SEPARATOR($pattern)")

    fun splitPair(text: String): Pair<String, String>? {
        if (text.length > 160) return null
        val raw = text.trim()
        val input = if (';' in raw) raw.replace(',', '.') else raw
        val match = pair.matchEntire(input) ?: (if (metric) metres.matchEntire(input) else null) ?: return null
        val (first, second) = match.destructured
        return (first to second).takeIf { parse(first, second) != null }
    }

    fun parse(first: String, second: String, initial: ProjectedCoordinate? = null): ProjectedCoordinate? {
        if (!supported) return null
        val a = value(first, if (metric) WebMercator.extent else 90.0) ?: return null
        val b = value(second, if (metric) WebMercator.extent else 180.0) ?: return null
        val parsed = if (metric) ProjectedCoordinate(a, b, system) else ProjectedCoordinate(b, a, system)
        if (initial == null || initial.coordinateSystem != system) return parsed
        val axes = formatCoordinateAxes(initial, format) ?: return parsed
        val unchangedFirst = first == axes.first
        val unchangedSecond = second == axes.second
        val keepX = if (metric) unchangedFirst else unchangedSecond
        val keepY = if (metric) unchangedSecond else unchangedFirst
        return parsed.copy(x = if (keepX) initial.x else parsed.x, y = if (keepY) initial.y else parsed.y)
    }

    private fun value(text: String, limit: Double): Double? {
        if (text.length > 80) return null
        val input = text.trim().replace(',', '.')
        if (!axis.matches(input)) return null
        val parts = numbers.findAll(input).map { it.value.toDouble() }.toList()
        val minutes = parts.getOrNull(1) ?: 0.0
        val seconds = parts.getOrNull(2) ?: 0.0
        if (minutes >= 60 || seconds >= 60) return null
        val magnitude = parts.first() + minutes / 60 + seconds / 3600
        if (magnitude > limit) return null
        return if (input.first() == '-' || input.first() == '−') -magnitude else magnitude
    }
}

internal fun TilePyramid.coveredCoordinate(point: ProjectedCoordinate): GeographicCoordinate? {
    if (point.coordinateSystem != CoordinateSystemId.Wgs84) return null
    return GeographicCoordinate(point.y, point.x).takeIf { positionOf(it) != null }
}
