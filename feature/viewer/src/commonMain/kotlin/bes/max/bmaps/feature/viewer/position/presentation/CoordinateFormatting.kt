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
import kotlin.math.abs
import kotlin.math.roundToLong

internal fun fixedDecimal(value: Double, decimals: Int): String {
    var factor = 1L
    repeat(decimals) { factor *= 10 }
    val rounded = (abs(value) * factor).roundToLong()
    val sign = if (value < 0 && rounded != 0L) "−" else ""
    return "$sign${rounded / factor}.${(rounded % factor).toString().padStart(decimals, '0')}"
}

internal fun formatCoordinate(point: ProjectedCoordinate, format: CoordinateFormat): String? =
    formatCoordinateAxes(point, format)?.coordinateText(point.coordinateSystem == CoordinateSystemId.WebMercator)

internal fun Pair<String, String>.coordinateText(projected: Boolean): String =
    if (projected) "X $first · Y $second m" else "$first  $second"

internal fun formatCoordinateAxes(point: ProjectedCoordinate, format: CoordinateFormat): Pair<String, String>? =
    when (point.coordinateSystem.value) {
        "EPSG:4326", "EPSG:4284", "EPSG:9475" ->
            angle(point.y, format) to angle(point.x, format)
        "EPSG:3857" -> fixedDecimal(point.x, 1) to fixedDecimal(point.y, 1)
        else -> null
    }

private fun angle(value: Double, format: CoordinateFormat): String {
    if (format == CoordinateFormat.DECIMAL_DEGREES) return "${fixedDecimal(value, 6)}°"
    val unitsPerDegree = if (format == CoordinateFormat.DEGREES_MINUTES) 60_000L else 36_000L
    val units = (abs(value) * unitsPerDegree).roundToLong()
    val sign = if (value < 0 && units != 0L) "−" else ""
    val degrees = units / unitsPerDegree
    val remainder = units % unitsPerDegree
    return if (format == CoordinateFormat.DEGREES_MINUTES) {
        "$sign$degrees° ${(remainder / 1000).toString().padStart(2, '0')}.${(remainder % 1000).toString().padStart(3, '0')}′"
    } else {
        "$sign$degrees° ${(remainder / 600).toString().padStart(2, '0')}′ ${((remainder % 600) / 10).toString().padStart(2, '0')}.${remainder % 10}″"
    }
}
