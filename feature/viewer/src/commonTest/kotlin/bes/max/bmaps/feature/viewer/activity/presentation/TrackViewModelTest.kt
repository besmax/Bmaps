/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.domain.activity.model.ActivityDurations
import bes.max.bmaps.domain.activity.model.ActivityEvent
import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityTime
import bes.max.bmaps.domain.activity.model.RouteDirection
import bes.max.bmaps.domain.activity.model.RoutePosition
import bes.max.bmaps.domain.activity.model.RouteSegment
import bes.max.bmaps.domain.activity.model.RouteVertex
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationAlert
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationCommand
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationMode
import bes.max.bmaps.domain.activity.navigation.ActivityNavigationState
import bes.max.bmaps.domain.activity.navigation.ActivityPositionPage
import bes.max.bmaps.domain.activity.navigation.ActivityPositionQuery
import bes.max.bmaps.domain.activity.recording.ActivityAction
import bes.max.bmaps.domain.activity.recording.ActivityCommand
import bes.max.bmaps.domain.activity.recording.ActivityLifecycle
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
import bmaps.feature.viewer.generated.resources.*
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TrackViewModelTest {
    @Test fun followingRouteAfterFreeRecordingCreatesAnotherActivityIdentity() = runTest {
        fixture { model, session ->
            model.prepareFree()
            model.start()
            runCurrent()
            model.await { it.metrics != null && !it.busy }
            val first = assertNotNull(session.live.value)
            assertNull(session.starts.single().route)
            session.live.value = first.copy(record = first.record.copy(status = ActivityStatus.COMPLETED,
                finishedAt = first.record.updatedAt))
            runCurrent()
            model.await { it.metrics == null }
            model.selectRoute("map:map:recorded-first")
            runCurrent()
            model.await { it.preparing && !it.busy }
            model.start()
            runCurrent()
            model.await { it.metrics != null && !it.busy }
            assertEquals(2, session.starts.size)
            val second = session.starts.last()
            assertNotEquals(first.record.id, second.id)
            assertEquals("map:map:recorded-first", second.route?.snapshot?.id)
            assertTrue(session.commands.isEmpty())
        }
    }

    @Test fun routePreparationKeepsReverseIntermediateStartAndDoesNotStartUntilRequested() = runTest {
        fixture { model, session ->
            model.mapCoverage(TilePyramid(ZoomRange(2, 2), 0, 0, 1, 1))
            model.selectRoute("route")
            runCurrent()
            model.await { it.preparing && !it.busy && it.coverageMissing }
            assertNull(session.live.value)
            model.reverse(true)
            model.segment(1)
            model.edge(1)
            model.profile(1)
            model.start()
            runCurrent()
            model.await { it.metrics != null && !it.busy }
            val request = session.starts.single()
            assertEquals(ActivityProfile.OFF_ROAD_MOTORCYCLE, request.profile)
            val selection = assertNotNull(request.route)
            assertEquals(RouteDirection.REVERSE, selection.direction)
            assertEquals(RoutePosition(1, 1, 1.0), selection.start)
            assertEquals(6, selection.snapshot.segments.sumOf { it.vertices.size })
            assertTrue(model.state.value.following)
            assertFalse(model.state.value.expanded)
            model.inspect()
            assertFalse(model.state.value.following)
            assertEquals(1, session.starts.size)
        }
    }

    @Test fun mapSelectionCanBeCancelledAndConfirmedWithoutStartingRecording() = runTest {
        fixture { model, session ->
            model.selectRoute("route")
            runCurrent()
            model.await { it.preparing && !it.busy }
            val original = model.state.value.startCoordinate
            val world = TilePyramid(ZoomRange(0, 0))
            val point = requireNotNull(bes.max.bmaps.core.mapengine.WebMercator.normalized(GeographicCoordinate(55.0005, 37.0)))
            val camera = bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot(1, world,
                bes.max.bmaps.core.mapengine.MapViewport(point),
                bes.max.bmaps.core.mapengine.MapWindow(point.x - 0.00001, point.y - 0.00001, point.x + 0.00001, point.y + 0.00001),
                androidx.compose.ui.unit.IntSize(1000, 1000), 1.0, 16.0)
            model.beginStartPick()
            model.followPosition()
            assertFalse(model.state.value.following)
            model.pickStart(point, camera, 1f)
            runCurrent()
            model.await { !it.pickLoading && it.pickOptions.isNotEmpty() }
            assertTrue(model.state.value.startFraction in 0.49..0.51)
            assertTrue(session.starts.isEmpty())
            model.closeStartPick(false)
            assertEquals(original, model.state.value.startCoordinate)
            assertTrue(model.state.value.expanded)
            model.beginStartPick()
            model.pickStart(point, camera, 1f)
            runCurrent()
            model.await { !it.pickLoading && it.pickOptions.isNotEmpty() }
            model.closeStartPick(true)
            assertFalse(model.state.value.pickingStart)
            model.start()
            runCurrent()
            model.await { it.metrics != null && !it.busy }
            assertTrue(requireNotNull(session.starts.single().route).start.fraction in 0.49..0.51)
        }
    }

    @Test fun deniedStartRemainsReviewableAndRouteFreeRetryUsesNoSnapshot() = runTest {
        fixture { model, session ->
            session.startFailure = ActivityFailure.PreciseLocationRequired
            model.prepareFree()
            model.start()
            runCurrent()
            model.await { !it.busy && it.error != null }
            assertTrue(model.state.value.preparing)
            assertEquals(Res.string.track_permission_required, model.state.value.error)
            assertNull(session.live.value)
            session.startFailure = null
            model.start()
            runCurrent()
            model.await { it.metrics != null && !it.busy }
            assertNull(session.starts.last().route)
            assertFalse(model.state.value.metrics!!.hasNavigation)
        }
    }

    @Test fun pauseAndFinishUseCurrentIdentityAndCollapsingNeverSendsACommand() = runTest {
        fixture { model, session ->
            model.prepareFree(); model.start(); runCurrent()
            model.await { it.metrics != null && !it.busy }
            model.collapse(); model.inspect(); model.followPosition()
            assertTrue(session.commands.isEmpty())
            model.pauseResume(); runCurrent()
            model.await { it.metrics?.resumable == true && !it.busy }
            val command = session.commands.single()
            val record = session.live.value!!.record
            assertEquals(record.id, command.activityId)
            assertEquals(record.sessionGeneration, command.sessionGeneration)
            assertEquals(ActivityAction.PAUSE, command.action)
            model.confirmFinish(true)
            assertEquals(1, session.commands.size)
            model.confirmFinish(false)
            assertEquals(ActivityStatus.PAUSED, record.status)
        }
    }

    @Test fun manualInspectionSurvivesScreenReentryAndGpsGapsUntilExplicitFollow() = runTest {
        fixture { model, session ->
            model.enterTrackScreen()
            assertTrue(model.state.value.following)
            val fix = bes.max.bmaps.core.location.LocationFix(50.0, 30.0, 3.0, 1000,
                speedMetersPerSecond = 3.0, courseDegrees = 359.0)
            model.mapLocation(fix, true)
            model.inspect()
            val next = fix.copy(timestampMillis = 2000, courseDegrees = 1.0)
            model.mapLocation(next, true)
            assertEquals(359.7f, assertNotNull(model.state.value.markerCourse), 0.001f)
            model.enterTrackScreen()
            model.mapLocation(next, true)
            assertEquals(359.7f, assertNotNull(model.state.value.markerCourse), 0.001f)
            model.mapLocation(null, false)
            assertNull(model.state.value.markerCourse)
            model.mapLocation(next.copy(timestampMillis = 3000), true)
            assertFalse(model.state.value.following)
            model.followPosition()
            assertTrue(model.state.value.following)
            assertTrue(session.commands.isEmpty())
        }
    }

    @Test fun pausedMapCourseDoesNotWriteTelemetryAndRetainsLastMarkerDirection() = runTest {
        fixture { model, session ->
            model.prepareFree(); model.start(); runCurrent()
            model.await { it.metrics != null && !it.busy }
            val fix = bes.max.bmaps.core.location.LocationFix(50.0, 30.0, 3.0, 1_000,
                speedMetersPerSecond = 3.0, courseDegrees = 359.0)
            model.mapLocation(fix, true)
            assertNotNull(model.state.value.markerCourse)
            model.pauseResume(); runCurrent()
            model.await { it.metrics?.resumable == true && !it.busy }
            model.mapLocation(fix.copy(speedMetersPerSecond = 0.0, courseDegrees = 10.0), true)
            assertEquals(359f, model.state.value.markerCourse)
            assertEquals("—", model.state.value.metrics?.course)
            model.mapLocation(fix, false)
            assertNull(model.state.value.markerCourse)
            assertEquals(1, session.commands.size)
        }
    }

    @Test fun completedLiveSnapshotClearsIndicatorAndAllowsAnotherPreparation() = runTest {
        fixture { model, session ->
            model.prepareFree(); model.start(); runCurrent()
            model.await { it.metrics != null && !it.busy }
            val live = assertNotNull(session.live.value)
            session.live.value = live.copy(record = live.record.copy(status = ActivityStatus.COMPLETED,
                finishedAt = live.record.updatedAt))
            runCurrent()
            model.await { it.metrics == null }
            model.prepareFree()
            assertTrue(model.state.value.preparing)
            assertTrue(session.commands.isEmpty())
        }
    }

    @Test fun fixtureWaitsForViewModelCancellationBeforeResettingMain() = runTest {
        var cleanupFinished = false
        fixture { model, _ ->
            model.viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        delay(1)
                        cleanupFinished = true
                    }
                }
            }
        }
        assertTrue(cleanupFinished)
    }

    private suspend fun TestScope.fixture(block: suspend (TrackViewModel, TrackTestSession) -> Unit) {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        val session = TrackTestSession()
        try {
            val model = TrackViewModel(session, TrackTestRepository(session), TrackTestRoutes())
            store.put("track", model)
            val scopeJob = model.viewModelScope.coroutineContext.job
            try {
                model.context("map")
                runCurrent()
                block(model, session)
            } finally {
                store.clear()
                scopeJob.join()
            }
        } finally {
            Dispatchers.resetMain()
        }
        assertFalse(session.commands.any { it.action == ActivityAction.FINISH })
    }
    private suspend fun TrackViewModel.await(predicate: (TrackState) -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5000) { state.first(predicate) }
    }
}

private class TrackTestSession : ActivitySession {
    override val live = MutableStateFlow<ActivityLiveState?>(null)
    override val active = live.map { it?.record }
    override val navigationAlerts = MutableSharedFlow<ActivityNavigationAlert>()
    val starts = mutableListOf<ActivityStartRequest>()
    val commands = mutableListOf<ActivityCommand>()
    var startFailure: ActivityFailure? = null
    override fun initialize() = Unit
    override suspend fun start(request: ActivityStartRequest): ActivityResult<ActivityRecord> {
        starts += request
        startFailure?.let { return ActivityResult.Failure(it) }
        val time = ActivityTime(1000, 1000, "clock")
        val navigation = request.route?.let { ActivityNavigationState(ActivityNavigationMode.PLANNED_ROUTE, it.snapshot.id,
            it.snapshot.revision, it.direction, it.start, it.start) }
        val record = ActivityRecord(request.id, 0, "generation", request.name, request.profile, ActivityStatus.RECORDING,
            time, time, request.route, navigation = navigation)
        live.value = ActivityLiveState(record, 0.0, ActivityDurations(0, 0, 0, 0))
        return ActivityResult.Success(record)
    }
    override suspend fun apply(command: ActivityCommand): ActivityResult<ActivityRecord> {
        commands += command
        val record = live.value!!.record
        val next = record.copy(status = ActivityLifecycle.next(record.status, command.action)!!,
            controlRevision = record.controlRevision + 1)
        live.value = live.value!!.copy(record = next)
        return ActivityResult.Success(next)
    }
    override suspend fun recover() = ActivityResult.Success(live.value?.record)
    override suspend fun navigate(command: ActivityNavigationCommand): ActivityResult<ActivityNavigationState> = ActivityResult.Failure(ActivityFailure.NotFound)
}

private class TrackTestRepository(private val session: TrackTestSession) : ActivityRepository {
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

private class TrackTestRoutes : ActivityRouteRepository {
    override suspend fun get(id: String) = ActivityResult.Success(ActivityRoute(id, 0, "Trail",
        listOf(RouteSegment("first", listOf(RouteVertex(GeographicCoordinate(55.0, 37.0)), RouteVertex(GeographicCoordinate(55.001, 37.0)), RouteVertex(GeographicCoordinate(55.002, 37.0)))),
            RouteSegment("second", listOf(RouteVertex(GeographicCoordinate(55.01, 37.0)), RouteVertex(GeographicCoordinate(55.011, 37.0)), RouteVertex(GeographicCoordinate(55.012, 37.0)))))))
    override suspend fun routes(query: ActivityRouteQuery) = ActivityResult.Success(ActivityRoutePage(emptyList(), null))
    override suspend fun saveImported(routes: List<ActivityRoute>) = ActivityResult.Success(Unit)
    override suspend fun save(route: ActivityRoute, expectedRevision: Long?): ActivityResult<ActivityRoute> = error("unused")
    override suspend fun derive(activityId: String, routeId: String): ActivityResult<ActivityRoute?> = error("unused")
    override suspend fun delete(id: String): ActivityResult<Unit> = error("unused")
}
