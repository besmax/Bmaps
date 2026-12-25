/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.core.location.LocationFix
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityValidation
import bes.max.bmaps.domain.activity.model.RoutePosition
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationAction
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationCommand
import bes.max.bmaps.domain.activity.recording.ActivityAction
import bes.max.bmaps.domain.activity.recording.ActivityCommand
import bes.max.bmaps.domain.activity.recording.ActivityLifecycle
import bes.max.bmaps.domain.activity.recording.ActivitySession
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bmaps.feature.viewer.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlin.uuid.Uuid
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.jetbrains.compose.resources.StringResource

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class TrackViewModel(
    private val session: ActivitySession,
    activities: ActivityRepository,
    routes: ActivityRouteRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(TrackState())
    internal val state = mutableState.asStateFlow()
    private val channel = Channel<TrackEvent>(Channel.BUFFERED)
    internal val events = channel.receiveAsFlow()
    private val startPicker = TrackStartPickingSession(viewModelScope, mutableState)
    private val active = TrackLiveSession(session, activities, mutableState, startPicker, ::error, channel)
    private val preparation = TrackRoutePreparation(viewModelScope, mutableState, startPicker, active, ::error)
    private val catalog = TrackRouteCatalog(routes, mutableState, ::error)
    private val annotationPreview = TrackAnnotationPreview(viewModelScope, mutableState)

    init {
        active.observe(viewModelScope)
    }

    fun mapLocation(fix: LocationFix?, usable: Boolean) = active.mapLocation(fix, usable)

    fun context(packageId: String?) = preparation.context(packageId)

    fun enterTrackScreen() = active.enterTrackScreen()

    fun mapCoverage(pyramid: TilePyramid?) = preparation.mapCoverage(pyramid)

    fun panel() { mutableState.update { it.copy(panelCollapsed = !it.panelCollapsed) } }

    fun toggle() {
        mutableState.update {
            it.copy(
                expanded = !it.expanded,
                menu = !it.menu && it.metrics == null,
                error = null
            )
        }
    }

    fun menu(show: Boolean) {
        mutableState.update { it.copy(menu = show) }
    }

    fun collapse() {
        startPicker.discard()
        mutableState.update {
            it.copy(
                expanded = false,
                menu = false,
                preparing = false,
                choosing = false,
                correcting = false,
                details = false
            )
        }
    }

    fun prepareFree() = preparation.prepareFree()

    fun chooseRoutes() {
        if (active.live != null || state.value.busy) return
        startPicker.discard()
        mutableState.update {
            it.copy(
                menu = false,
                choosing = true,
                expanded = true,
                preparing = false,
                error = null,
                routes = emptyList<TrackRouteItem>().toImmutableList()
            )
        }
        work { catalog.load(false) }
    }

    fun loadMoreRoutes() = work { catalog.load(true) }

    fun refreshRoutes() {
        if (state.value.choosing) work { catalog.load(false) }
    }

    fun selectRoute(id: String) = work { preparation.selectRoute(catalog, id) }

    fun inspectAnnotation(annotation: Annotation?) = annotationPreview.inspectAnnotation(annotation)

    fun followAnnotation(annotation: Annotation) = work { preparation.followAnnotation(annotation) }

    fun profile(index: Int) {
        if (index in ActivityProfile.entries.indices) mutableState.update { it.copy(profile = index) }
    }

    fun reverse(value: Boolean) = preparation.reverse(value)

    fun segment(index: Int) = preparation.segment(index)

    fun edge(index: Int) = preparation.edge(index)

    fun start() = work {
        if (active.live != null || !state.value.preparing || state.value.pickingStart) return@work
        val request = preparation.startRequest()
        if (ActivityValidation.start(request) != null) {
            error(ActivityFailure.InvalidInput("start")); return@work
        }
        when (val result = session.start(request)) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> {
                channel.trySend(TrackEvent.Started(result.value.packageId))
                mutableState.update {
                    it.copy(
                        preparing = false,
                        choosing = false,
                        expanded = false,
                        menu = false,
                        following = true,
                        error = null
                    )
                }
            }
        }
    }

    fun recover() = work {
        when (val result = session.recover()) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> mutableState.update {
                it.copy(
                    error = null,
                    finishConfirmation = false
                )
            }
        }
    }

    fun pauseResume() =
        action(if (active.live?.record?.status == ActivityStatus.RECORDING) ActivityAction.PAUSE else ActivityAction.RESUME)

    fun markControlPoint() = action(ActivityAction.MARK_CONTROL_POINT)

    fun confirmFinish(show: Boolean) {
        mutableState.update { it.copy(finishConfirmation = show) }
    }

    fun finish() = action(ActivityAction.FINISH)

    fun returnAlongRecording() = navigate(ActivityNavigationAction.RETURN_ALONG_RECORDING)

    fun followPlanned() = navigate(ActivityNavigationAction.FOLLOW_PLANNED)

    fun toggleAlerts() = navigate(
        ActivityNavigationAction.SET_ALERTS_ENABLED,
        alerts = !(active.live?.record?.navigation?.alertsEnabled ?: true)
    )

    fun correct() = work { preparation.correct() }

    fun applyCorrection() {
        val state = state.value
        if (!state.correcting || state.pickingStart) return
        val position = RoutePosition(state.segment, state.edge, state.startFraction)
        if (active.navigationRoute?.let {
                ActivityValidation.validRoutePosition(
                    it,
                    position
                )
            } != true) return
        navigate(ActivityNavigationAction.CORRECT_POSITION, position)
    }

    fun beginStartPick() = startPicker.begin()

    fun pickStart(point: MapPoint, camera: MapCameraSnapshot, density: Float) =
        preparation.pickStart(point, camera, density)

    fun nextStartPick() = startPicker.next()

    fun closeStartPick(confirm: Boolean) = startPicker.close(confirm)

    fun selectionCoordinate(): TrackCoordinate? = state.value.startCoordinate

    fun followPosition() = active.followPosition()

    fun inspect() {
        mutableState.update { it.copy(following = false) }
    }

    fun details(show: Boolean) {
        mutableState.update { it.copy(details = show) }
    }

    private fun action(action: ActivityAction) = work {
        val record = active.live?.record ?: return@work
        if (ActivityLifecycle.next(record.status, action) == null) {
            error(ActivityFailure.InvalidTransition(record.status, action)); return@work
        }
        val command = ActivityCommand(
            Uuid.random().toString(),
            record.id,
            record.sessionGeneration,
            record.controlRevision,
            action
        )
        when (val result = session.apply(command)) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> {
                mutableState.update { it.copy(finishConfirmation = false, error = null) }
                if (action == ActivityAction.FINISH) channel.trySend(TrackEvent.Completed(record.id))
                if (action == ActivityAction.MARK_CONTROL_POINT) channel.trySend(
                    TrackEvent.Message(
                        Res.string.track_point_saved
                    )
                )
            }
        }
    }

    private fun navigate(
        action: ActivityNavigationAction,
        position: RoutePosition? = null,
        alerts: Boolean? = null
    ) = work {
        val record = active.live?.record ?: return@work
        if (state.value.pickingStart) return@work
        val command = ActivityNavigationCommand(
            Uuid.random().toString(),
            record.id,
            record.sessionGeneration,
            record.navigation?.revision ?: 0,
            action,
            position,
            alerts
        )
        if (ActivityValidation.navigationCommand(command) != null) {
            error(ActivityFailure.InvalidInput("navigation")); return@work
        }
        when (val result = session.navigate(command)) {
            is ActivityResult.Failure -> error(result.reason)
            is ActivityResult.Success -> mutableState.update {
                it.copy(
                    correcting = false,
                    error = null
                )
            }
        }
    }

    private fun work(block: suspend () -> Unit) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error(ActivityFailure.StorageUnavailable)
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun error(failure: ActivityFailure) {
        val text: StringResource = when (failure) {
            ActivityFailure.PermissionRequired, ActivityFailure.PreciseLocationRequired -> Res.string.track_permission_required
            ActivityFailure.LocationDisabled -> Res.string.track_location_disabled
            ActivityFailure.RevisionConflict, ActivityFailure.StaleSession -> Res.string.track_state_changed
            ActivityFailure.CapacityExceeded -> Res.string.track_capacity
            ActivityFailure.AnotherActivityActive, ActivityFailure.ActivityBusy -> Res.string.track_busy
            is ActivityFailure.InvalidInput, ActivityFailure.NotFound -> Res.string.track_invalid
            else -> Res.string.track_storage_error
        }
        mutableState.update { it.copy(error = text) }
    }
}
