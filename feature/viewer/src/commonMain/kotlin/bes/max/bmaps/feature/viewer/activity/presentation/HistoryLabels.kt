/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bmaps.feature.viewer.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal fun historyFailure(reason: ActivityFailure): StringResource = when (reason) {
    ActivityFailure.ActivityBusy, ActivityFailure.AnotherActivityActive -> Res.string.history_active_protected
    ActivityFailure.RevisionConflict -> Res.string.history_changed
    ActivityFailure.CapacityExceeded -> Res.string.history_limit
    else -> Res.string.history_error
}

internal fun historyStatus(status: ActivityStatus): StringResource = when (status) {
    ActivityStatus.RECORDING -> Res.string.track_recording
    ActivityStatus.PAUSED -> Res.string.track_paused
    ActivityStatus.INTERRUPTED -> Res.string.track_interrupted
    ActivityStatus.FINALIZING -> Res.string.track_finalizing
    ActivityStatus.COMPLETED -> Res.string.track_completed
}

internal fun historyProfile(profile: ActivityProfile): StringResource = when (profile) {
    ActivityProfile.HIKING -> Res.string.track_hiking
    ActivityProfile.OFF_ROAD_MOTORCYCLE -> Res.string.track_motorcycle
    ActivityProfile.ROAD_TRAVEL -> Res.string.track_road
}
