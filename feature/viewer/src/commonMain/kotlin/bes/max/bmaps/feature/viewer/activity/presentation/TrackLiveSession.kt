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
    private val startPicker: TrackStartPickingSession,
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

    fun observe(scope: CoroutineScope) {
        session.initialize()
        scope.launch { observeLive() }
        scope.launch { observeNavigation() }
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

    private suspend fun observeLive() {
        session.live.collect { snapshot ->
            val value = snapshot?.takeIf { it.record.status != ActivityStatus.COMPLETED }
            val current = mutableState.value
            if ((current.correcting && value == null) || (current.preparing && value != null)) {
                startPicker.discard()
            }
            live = value
            mutableState.update { current ->
                current.copy(
                    metrics = value?.let { trackMetrics(it, navigationRoute).copy(course = course.label) },
                    packageId = value?.record?.packageId,
                    correcting = current.correcting && value != null,
                    preparing = current.preparing && value == null,
                    choosing = current.choosing && value == null,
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

    private suspend fun observeNavigation() {
        session.active.map { record ->
            record?.let { Triple(it.id, it.route?.snapshot?.id, it.navigation?.routeId) }
        }.distinctUntilChanged().collectLatest { key ->
            if (mutableState.value.correcting) {
                startPicker.discard()
                mutableState.update { it.copy(correcting = false) }
            }
            navigationRoute = null
            if (key == null) {
                mutableState.update { it.copy(planned = persistentListOf(), guidance = persistentListOf()) }
            } else {
                loadNavigation(key.first)
            }
        }
    }

    private suspend fun loadNavigation(id: String) {
        val record = live?.record?.takeIf { it.id == id }
            ?: (activities.get(id) as? ActivityResult.Success)?.value
            ?: return
        val planned = withContext(Dispatchers.Default) {
            record.route?.snapshot?.let(::trackPreview).orEmpty().toImmutableList()
        }
        when (val result = activities.navigationRoute(id)) {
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
}
