/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapViewport
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.WebMercator
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.domain.activity.model.ActivityDurations
import bes.max.bmaps.domain.activity.model.ActivityEvent
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityTime
import bes.max.bmaps.domain.activity.model.RouteSegment
import bes.max.bmaps.domain.activity.model.RouteVertex
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationAlert
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationCommand
import bes.max.bmaps.domain.activity.navigation.ActivityPositionPage
import bes.max.bmaps.domain.activity.navigation.ActivityPositionQuery
import bes.max.bmaps.domain.activity.recording.ActivityCommand
import bes.max.bmaps.domain.activity.recording.ActivityLiveState
import bes.max.bmaps.domain.activity.recording.ActivitySession
import bes.max.bmaps.domain.activity.recording.ActivityStartRequest
import bes.max.bmaps.domain.activity.repository.ActivityCommit
import bes.max.bmaps.domain.activity.repository.ActivityEventPage
import bes.max.bmaps.domain.activity.repository.ActivityEventQuery
import bes.max.bmaps.domain.activity.repository.ActivityHistoryPage
import bes.max.bmaps.domain.activity.repository.ActivityHistoryQuery
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bes.max.bmaps.domain.activity.repository.ActivityRoutePage
import bes.max.bmaps.domain.activity.repository.ActivityRouteQuery
import bes.max.bmaps.domain.activity.repository.ActivityRouteRepository
import bes.max.bmaps.domain.activity.repository.TelemetryPage
import bes.max.bmaps.domain.activity.repository.TelemetryQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TrackStartLifecycleTest {
    private val point = requireNotNull(WebMercator.normalized(GeographicCoordinate(55.0005, 37.0)))
    private val camera = MapCameraSnapshot(
        1, TilePyramid(ZoomRange(0, 0)), MapViewport(point),
        MapWindow(point.x - 0.00001, point.y - 0.00001, point.x + 0.00001, point.y + 0.00001),
        IntSize(1000, 1000), 1.0, 16.0
    )

    @Test
    fun freeRecordingDiscardsPendingRouteTap() = withRoute {
        beginStartPick()
        pickStart(point, camera, 1f)
        prepareFree()
        assertFalse(state.value.pickingStart)
        assertFalse(state.value.pickLoading)
        assertNull(state.value.startCoordinate)
        assertTrue(state.value.selectedSection.isEmpty())
    }

    @Test
    fun backRestoresOriginalPositionAndDiscardsLateSwitch() = withRoute {
        reverse(true)
        val before = state.value
        beginStartPick()
        pickStart(point, camera, 1f)
        await { it.pickOptions.isNotEmpty() }
        closeStartPick(false)
        nextStartPick()
        assertEquals(before.startCoordinate, state.value.startCoordinate)
        assertEquals(before.selectedSection, state.value.selectedSection)
        assertTrue(state.value.pickOptions.isEmpty())
    }

    @Test
    fun replacingRouteDiscardsCandidatesEvenForSameId() = withRoute {
        beginStartPick()
        pickStart(point, camera, 1f)
        await { it.pickOptions.isNotEmpty() }
        selectRoute("map:map:route")
        await { !it.busy }
        assertFalse(state.value.pickingStart)
        assertTrue(state.value.pickOptions.isEmpty())
        assertEquals(0.0, state.value.startFraction)
    }

    @Test
    fun resumedActivityWinsOverPendingPreparation() = withRoute { session ->
        selectRoute("map:map:other")
        session.restore()
        await { it.metrics != null && !it.busy }
        assertFalse(state.value.preparing)
    }

    @Test
    fun missKeepsLastMarkerButDisablesConfirmation() = withRoute {
        beginStartPick()
        pickStart(point, camera, 1f)
        await { it.pickOptions.isNotEmpty() }
        val marker = state.value.startCoordinate
        pickStart(MapPoint(point.x + 0.000005, point.y), camera, 1f)
        await { it.error != null && !it.pickLoading }
        closeStartPick(true)
        assertTrue(state.value.pickingStart)
        assertTrue(state.value.pickOptions.isEmpty())
        assertEquals(marker, state.value.startCoordinate)
    }

    @Test
    fun backAndReentryIgnoreHitQueuedForDelivery() = runTest {
        val route = Routes().route("map:map:route")
        val start = route.startSelection(routeStartPick(route, 0, 0, 0.0))
        val state = MutableStateFlow(TrackState(preparing = true, start = start))
        val picker = TrackStartPickingSession(this, state, StandardTestDispatcher(testScheduler))
        picker.begin()
        picker.pick(route, point, camera, 1f)
        yield() // Dispatch the scan.
        yield() // Finish geometry before its continuation runs on the owner.
        assertTrue(state.value.pickLoading)
        picker.close(false)
        picker.begin()
        runCurrent()
        assertTrue(state.value.pickingStart)
        assertFalse(state.value.pickLoading)
        assertTrue(state.value.pickOptions.isEmpty())
        assertEquals(0.0, state.value.startFraction)
    }

    private fun withRoute(block: suspend TrackViewModel.(IdleSession) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val session = IdleSession()
            val model = TrackViewModel(session, Records(session), Routes())
            store.put("track", model)
            val job = model.viewModelScope.coroutineContext.job
            try {
                model.context("map")
                model.selectRoute("map:map:route")
                model.await { it.preparing && !it.busy }
                model.block(session)
            } finally {
                store.clear()
                job.join()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun TrackViewModel.await(predicate: (TrackState) -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5000) { state.first(predicate) }
    }

    private class IdleSession : ActivitySession {
        override val live = MutableStateFlow<ActivityLiveState?>(null)
        override val active = live.map { it?.record }
        override val navigationAlerts = MutableSharedFlow<ActivityNavigationAlert>()

        fun restore() {
            val time = ActivityTime(1000, 1000, "clock")
            val record = ActivityRecord(
                "live", 0, "generation", "Active", ActivityProfile.entries.first(),
                ActivityStatus.RECORDING, time, time, null
            )
            live.value = ActivityLiveState(record, 0.0, ActivityDurations(0, 0, 0, 0))
        }

        override fun initialize() = Unit
        override suspend fun start(request: ActivityStartRequest) = error("unexpected start")
        override suspend fun apply(command: ActivityCommand) = error("unexpected command")
        override suspend fun recover() = ActivityResult.Success(null)
        override suspend fun navigate(command: ActivityNavigationCommand) = error("unexpected navigation")
    }

    private class Records(private val session: IdleSession) : ActivityRepository {
        override suspend fun get(id: String): ActivityResult<ActivityRecord> = session.live.value?.record?.let { ActivityResult.Success(it) } ?: ActivityResult.Failure(ActivityFailure.NotFound)
        override suspend fun navigationRoute(activityId: String) = ActivityResult.Success(session.live.value?.record?.route?.snapshot)
        override suspend fun positions(activityId: String, query: ActivityPositionQuery) = ActivityResult.Success(ActivityPositionPage(emptyList(), null))
        override suspend fun create(record: ActivityRecord, started: ActivityEvent): ActivityResult<ActivityRecord> = error("unused")
        override suspend fun commit(value: ActivityCommit): ActivityResult<ActivityRecord> = error("unused")
        override suspend fun history(query: ActivityHistoryQuery): ActivityResult<ActivityHistoryPage> = error("unused")
        override suspend fun telemetry(activityId: String, query: TelemetryQuery): ActivityResult<TelemetryPage> = error("unused")
        override suspend fun events(activityId: String, query: ActivityEventQuery): ActivityResult<ActivityEventPage> = error("unused")
        override suspend fun delete(id: String): ActivityResult<Unit> = error("unused")
        override suspend fun reconcile() = ActivityResult.Success(Unit)
        override suspend fun appliedCommand(activityId: String, commandId: String): ActivityResult<ActivityRecord?> = error("unused")
        override fun observeActive() = session.active
    }

    private class Routes : ActivityRouteRepository {
        override suspend fun get(id: String) = ActivityResult.Success(route(id))

        fun route(id: String): ActivityRoute {
            val segments = listOf(segment("first", 55.0), segment("second", 55.01))
            return ActivityRoute(id, 0, "Trail", segments)
        }

        override suspend fun routes(query: ActivityRouteQuery) = ActivityResult.Success(ActivityRoutePage(emptyList(), null))
        override suspend fun saveImported(routes: List<ActivityRoute>) = error("unexpected copy")
        override suspend fun save(route: ActivityRoute, expectedRevision: Long?): ActivityResult<ActivityRoute> = error("unused")
        override suspend fun derive(activityId: String, routeId: String): ActivityResult<ActivityRoute?> = error("unused")
        override suspend fun delete(id: String): ActivityResult<Unit> = error("unused")

        private fun segment(id: String, latitude: Double) = RouteSegment(
            id, List(3) { RouteVertex(GeographicCoordinate(latitude + it * 0.001, 37.0)) }
        )
    }
}
