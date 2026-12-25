/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.location.LocationFix
import bes.max.bmaps.domain.activity.model.ActivityDurations
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityTime
import bes.max.bmaps.domain.activity.recording.ActivityLiveState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrackMapCourseTest {
    private val fix = LocationFix(50.0, 30.0, 3.0, 1000, speedMetersPerSecond = 3.0, courseDegrees = 359.0)

    @Test
    fun navigationRefreshKeepsLatestCourseUntilLocationIsUnavailable() {
        val time = ActivityTime(1000, 1000, "clock")
        val record = ActivityRecord(
            "active", 0, "generation", "Walk", ActivityProfile.HIKING,
            ActivityStatus.RECORDING, time, time, null
        )
        val live = ActivityLiveState(record, 0.0, ActivityDurations(0, 0, 0, 0))
        val course = TrackMapCourse()
        course.update(fix, true)
        assertEquals("359°", course.navigationMetrics(live, null).course)
        assertNull(course.update(null, false))
        assertEquals("—", course.navigationMetrics(live, null).course)
    }

    @Test
    fun repeatedFixDoesNotSmoothTwiceAcrossNorth() {
        val course = TrackMapCourse()
        val next = fix.copy(timestampMillis = 2000, courseDegrees = 1.0)
        assertEquals(359f, course.update(fix, true))
        assertEquals(359.7f, course.update(next, true))
        assertEquals(359.7f, course.update(next, true))
        assertEquals("1°", course.label)
    }
}
