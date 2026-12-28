/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.core.location.LocationFix
import bes.max.bmaps.domain.activity.model.ActivityDataAvailability
import bes.max.bmaps.domain.activity.model.ActivityEventKind
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.PositionMeasurement
import bes.max.bmaps.domain.activity.recording.ActivityLiveState
import bes.max.bmaps.domain.activity.recording.ActivitySession
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bmaps.feature.viewer.generated.resources.*
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal class TrackLiveSession(
    private val session: ActivitySession,
    private val activities: ActivityRepository,
    private val mutableState: MutableStateFlow<TrackState>,
    private val error: (ActivityFailure) -> Unit,
    private val channel: Channel<TrackEvent>,
) {
    private val course = TrackMapCourse()
    private val recorded = TrackRecordedPath(activities, mutableState, error)
    private var trackScreenEntered = false
    var live: ActivityLiveState? = null
        private set
    var navigationRoute: ActivityRoute? = null
        private set

    fun observe(scope: CoroutineScope, sessionChanged: () -> Unit, navigationChanged: () -> Unit) {
        session.initialize()
        scope.launch { observeLive(sessionChanged) }
        scope.launch { observeNavigation(navigationChanged) }
        scope.launch { recorded.observe(session) }
        scope.launch { observeAlerts() }
    }

    fun mapLocation(fix: LocationFix?, usable: Boolean) {
        val marker = course.update(fix, usable)
        mutableState.update {
            it.copy(markerCourse = marker, metrics = it.metrics?.copy(course = course.label))
        }
    }

    fun enterTrackScreen() {
        if (trackScreenEntered) return
        trackScreenEntered = true
        followPosition()
    }

    fun followPosition() {
        mutableState.update { if (it.pickingStart) it else it.copy(following = true) }
    }

    private suspend fun observeLive(sessionChanged: () -> Unit) {
        session.live.collect { snapshot ->
            val value = snapshot?.takeIf { it.record.status != ActivityStatus.COMPLETED }
            val previous = live?.record
            live = value
            if (previous?.id != value?.record?.id || previous?.sessionGeneration != value?.record?.sessionGeneration) {
                sessionChanged()
            }
            mutableState.update { current ->
                current.copy(
                    metrics = value?.let { course.navigationMetrics(it, navigationRoute) },
                    packageId = value?.record?.packageId,
                    position = (value?.position?.measurement as? PositionMeasurement)?.coordinate?.takeIf {
                        value.record.status == ActivityStatus.RECORDING &&
                            value.positionAvailability == ActivityDataAvailability.LIVE && value.failure == null
                    }?.let { TrackCoordinate(it.latitude, it.longitude) },
                    positionId = value?.position?.id,
                    following = current.following && (value != null || trackScreenEntered),
                )
            }
        }
    }

    private suspend fun observeNavigation(navigationChanged: () -> Unit) {
        session.active.distinctUntilChangedBy { record ->
            record?.let {
                NavigationKey(
                    it.id, it.sessionGeneration, it.route?.snapshot?.id, it.route?.snapshot?.revision,
                    it.navigation?.routeId, it.navigation?.routeRevision,
                )
            }
        }.collectLatest { record ->
            navigationRoute = null
            navigationChanged()
            if (record == null) {
                mutableState.update { it.copy(planned = persistentListOf(), guidance = persistentListOf()) }
            } else {
                loadNavigation(record)
            }
        }
    }

    private suspend fun loadNavigation(record: ActivityRecord) {
        val planned = withContext(Dispatchers.Default) {
            record.route?.snapshot?.let(::trackPreview).orEmpty().toImmutableList()
        }
        val result = activities.navigationRoute(record.id)
        currentCoroutineContext().ensureActive()
        when (result) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> {
                navigationRoute = result.value
                val guidance = withContext(Dispatchers.Default) {
                    result.value?.let(::trackPreview).orEmpty().toImmutableList()
                }
                mutableState.update {
                    it.copy(
                        planned = planned,
                        guidance = guidance,
                        metrics = live?.let { value -> course.navigationMetrics(value, result.value) }
                    )
                }
            }
        }
    }

    private suspend fun observeAlerts() {
        session.navigationAlerts.collect { alert ->
            val label = when (alert.kind) {
                ActivityEventKind.ROUTE_DEVIATED, ActivityEventKind.ROUTE_DEVIATION_REMINDER -> Res.string.track_off_route
                ActivityEventKind.ROUTE_REJOINED -> Res.string.track_rejoined
                ActivityEventKind.ROUTE_GAP -> Res.string.track_segment_gap
                ActivityEventKind.ROUTE_END -> Res.string.track_end_reached
                ActivityEventKind.CONTROL_POINT -> Res.string.track_control_reached
                else -> null
            }
            if (label != null) channel.trySend(TrackEvent.Message(label, haptic = true))
        }
    }

    private data class NavigationKey(
        val activityId: String,
        val generation: String,
        val plannedId: String?,
        val plannedRevision: Long?,
        val routeId: String?,
        val routeRevision: Long?,
    )
}
