/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.location.LocationFix
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.recording.ActivityLiveState

internal class TrackMapCourse {
    private var lastCourseFix: LocationFix? = null
    private var markerCourse: Double? = null
    var label = "—"
        private set

    fun update(fix: LocationFix?, usable: Boolean): Float? {
        val course = fix?.courseDegrees?.takeIf {
            usable && it.isFinite() && it in 0.0..<360.0 &&
                (fix.speedMetersPerSecond ?: 0.0) >= 1.0 && fix.accuracyMeters <= 35.0
        }
        if (course != null && fix != lastCourseFix) {
            lastCourseFix = fix
            val previous = markerCourse
            markerCourse = if (previous == null) course else {
                val normalized = (previous % 360.0 + 360.0) % 360.0
                previous + ((course - normalized + 540.0) % 360.0 - 180.0) * 0.35
            }
        }
        label = course?.let { trackNumber(it, 0) + "°" } ?: "—"
        return markerCourse?.takeIf { usable && fix != null }?.toFloat()
    }

    fun navigationMetrics(live: ActivityLiveState, route: ActivityRoute?): TrackMetrics =
        trackMetrics(live, route).copy(course = label)
}
