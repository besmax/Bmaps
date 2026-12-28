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
import bes.max.bmaps.domain.activity.model.*
import bes.max.bmaps.domain.activity.navigation.*
import bes.max.bmaps.domain.activity.recording.*
import bes.max.bmaps.domain.activity.repository.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class TrackPreparationLifecycleTest {
    private val route = ActivityRoute(
        "map:map:trail", 0, "Trail",
        listOf(RouteSegment("segment", List(2) { RouteVertex(GeographicCoordinate(55.0 + it * 0.001, 37.0)) }))
    )
    private val session = Session()
    private val routes = Routes()

    @Test
    fun mapChangeDuringImportCannotSubmitRecordingForTheOldMap() = withModel {
        routes.importGate = CompletableDeferred()
        routes.result.complete(ActivityResult.Success(route.copy(id = "global")))
        selectRoute("global")
        awaitState { it.preparing && !it.busy }
        start()
        routes.importStarted.await()
        context("other")
        routes.importGate?.complete(Unit)
        awaitState { !it.busy }
        assertTrue(session.starts.isEmpty())
    }

    @Test
    fun queuedCorrectionCannotAdoptANewerCheckpointRevision() = withModel {
        session.follow(route)
        awaitState { it.guidance.isNotEmpty() }
        correct()
        awaitState { it.correcting && !it.busy }
        val live = checkNotNull(session.live.value)
        val navigation = checkNotNull(live.record.navigation)
        session.live.value = live.copy(record = live.record.copy(navigation = navigation.copy(revision = 1)))
        applyCorrection()
        awaitState { !it.busy }
        assertEquals(navigation.revision, session.commands.single().expectedNavigationRevision)
    }

    @Test
    fun rejectedImportKeepsPreparationAndDoesNotStartRecording() = withModel {
        routes.importResult = ActivityResult.Failure(ActivityFailure.StorageUnavailable)
        routes.result.complete(ActivityResult.Success(route.copy(id = "global")))
        selectRoute("global")
        awaitState { it.preparing && !it.busy }
        start()
        awaitState { !it.busy }
        assertTrue(state.value.preparing)
        assertTrue(state.value.error != null)
        assertTrue(session.starts.isEmpty())
    }

    @Test
    fun cancellingAnUnassignedRoutePreviewDoesNotImportIt() = withModel {
        routes.result.complete(ActivityResult.Success(route.copy(id = "global")))
        selectRoute("global")
        awaitState { it.preparing && !it.busy }
        collapse()
        assertTrue(routes.imports.isEmpty())
    }

    @Test
    fun retryingStartReusesTheConfirmedMapCopy() = withModel {
        routes.result.complete(ActivityResult.Success(route.copy(id = "global")))
        selectRoute("global")
        awaitState { it.preparing && !it.busy }
        assertTrue(routes.imports.isEmpty())
        repeat(2) {
            start()
            awaitState { !it.busy }
        }
        val copy = routes.imports.single()
        assertEquals("map", routePackageId(copy.id))
        assertEquals(listOf(copy, copy), session.starts.map { it.route?.snapshot })
    }

    @Test
    fun replacingNavigationClosesCorrectionAndDiscardsItsMapDraft() = withModel {
        session.follow(route)
        awaitState { it.guidance.isNotEmpty() }
        correct()
        awaitState { it.correcting && !it.busy }
        assertFalse(state.value.preparing)
        assertEquals(0.25, state.value.startFraction)
        beginStartPick()
        assertTrue(state.value.pickingStart)

        session.follow(route.copy(id = "return", name = "Return"), returning = true)
        awaitState { it.metrics?.returning == true && !it.correcting }
        closeStartPick(confirm = false)
        assertFalse(state.value.pickingStart)
        assertFalse(state.value.preparing)
        assertFalse(state.value.expanded)
    }

    @Test
    fun collapseWhileResolvingRouteRejectsLatePreparation() = withModel {
        chooseRoutes()
        awaitState { it.choosing && !it.busy }
        selectRoute(route.id)
        routes.requested.await()
        collapse()
        routes.result.complete(ActivityResult.Success(route))
        awaitState { !it.busy }
        assertFalse(state.value.preparing)
        assertFalse(state.value.choosing)
        assertFalse(state.value.expanded)
        assertNull(state.value.start)
    }

    @Test
    fun changingMapWhileResolvingRouteRejectsThePreviousMapSelection() = withModel {
        selectRoute(route.id)
        routes.requested.await()
        context("other")
        routes.result.complete(ActivityResult.Success(route))
        awaitState { !it.busy }
        assertFalse(state.value.preparing)
        assertNull(state.value.route)
        assertNull(state.value.error)
    }

    @Test
    fun repeatingMapContextKeepsPendingSelection() = withModel {
        selectRoute(route.id)
        routes.requested.await()
        context("map")
        routes.result.complete(ActivityResult.Success(route))
        awaitState { !it.busy }
        assertTrue(state.value.preparing)
        assertEquals(route.name, state.value.route?.name)
    }

    @Test
    fun changingMapRetiresConfirmedPreparationAndPicker() = withModel {
        routes.result.complete(ActivityResult.Success(route))
        selectRoute(route.id)
        awaitState { it.preparing && !it.busy }
        beginStartPick()
        context("other")
        assertFalse(state.value.pickingStart)
        assertFalse(state.value.preparing)
        assertFalse(state.value.expanded)
        assertNull(state.value.route)
        assertNull(state.value.start)
    }

    @Test
    fun changingMapRetiresRouteChooser() = withModel {
        chooseRoutes()
        context("other")
        assertFalse(state.value.choosing)
        assertFalse(state.value.expanded)
    }

    @Test
    fun collapsedLookupCannotBlockNewPreparation() = withModel {
        selectRoute(route.id)
        routes.requested.await()
        collapse()
        val busyAfterCollapse = state.value.busy
        prepareFree()
        routes.result.complete(ActivityResult.Success(route))
        checkNotNull(currentCoroutineContext()[TestCoroutineScheduler]).runCurrent()
        assertFalse(busyAfterCollapse)
        assertTrue(state.value.preparing)
        assertNull(state.value.route)
    }

    @Test
    fun startingLiveSessionRetiresPendingRouteLookup() = withModel {
        chooseRoutes()
        awaitState { it.choosing && !it.busy }
        selectRoute(route.id)
        routes.requested.await()
        session.follow(route)
        awaitState { it.metrics != null }
        routes.result.complete(ActivityResult.Success(route))
        awaitState { !it.busy }
        assertFalse(state.value.choosing)
        assertFalse(state.value.preparing)
        assertFalse(state.value.correcting)
    }

    @Test
    fun exhaustedRoutePageDoesNotRequestFirstPageAgain() = withModel {
        chooseRoutes()
        awaitState { it.choosing && !it.busy }
        assertFalse(state.value.moreRoutes)
        loadMoreRoutes()
        awaitState { !it.busy }
        assertEquals(1, routes.pages)
    }

    @Test
    fun replacingRevisionOfSameRouteCancelsStaleCorrection() = withModel {
        session.follow(route)
        awaitState { it.guidance.isNotEmpty() }
        correct()
        awaitState { it.correcting && !it.busy }
        session.follow(route.copy(revision = route.revision + 1))
        checkNotNull(currentCoroutineContext()[TestCoroutineScheduler]).runCurrent()
        assertFalse(state.value.correcting)
    }

    @Test
    fun collapseDuringCorrectionKeepsItClosed() = withModel {
        session.follow(route)
        awaitState { it.guidance.isNotEmpty() }
        correct()
        collapse()
        awaitState { !it.busy }
        assertFalse(state.value.correcting)
        assertFalse(state.value.expanded)
    }

    private fun withModel(block: suspend TrackViewModel.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val model = TrackViewModel(session, session, routes)
            store.put("track", model)
            val job = model.viewModelScope.coroutineContext.job
            try {
                model.context("map")
                runCurrent()
                model.block()
            } finally {
                store.clear()
                job.join()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private suspend fun TrackViewModel.awaitState(predicate: (TrackState) -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5000) { state.first(predicate) }
    }

    private class Session : ActivitySession, ActivityRepository {
        override val live = MutableStateFlow<ActivityLiveState?>(null)
        override val active = live.map { it?.record }
        override val navigationAlerts = MutableSharedFlow<ActivityNavigationAlert>()
        val commands = mutableListOf<ActivityNavigationCommand>()
        val starts = mutableListOf<ActivityStartRequest>()
        private var guidance: ActivityRoute? = null

        fun follow(route: ActivityRoute, returning: Boolean = false) {
            val time = ActivityTime(1000, 1000, "clock")
            val start = RoutePosition(0, 0, if (returning) 1.0 else 0.25)
            val direction = if (returning) RouteDirection.REVERSE else RouteDirection.FORWARD
            val mode = if (returning) ActivityNavigationMode.RECORDED_RETURN else ActivityNavigationMode.PLANNED_ROUTE
            val record = ActivityRecord(
                "live", 0, "generation", "Active", ActivityProfile.HIKING, ActivityStatus.RECORDING, time, time,
                live.value?.record?.route ?: RouteSelection(route, direction, start),
                navigation = ActivityNavigationState(mode, route.id, route.revision, direction, start, start)
            )
            guidance = route
            live.value = ActivityLiveState(record, 0.0, ActivityDurations(0, 0, 0, 0))
        }

        override fun initialize() = Unit
        override fun observeActive() = active
        override suspend fun get(id: String) = ActivityResult.Success(checkNotNull(live.value).record)
        override suspend fun navigationRoute(activityId: String) = ActivityResult.Success(guidance)
        override suspend fun positions(activityId: String, query: ActivityPositionQuery) = awaitCancellation()
        override suspend fun start(request: ActivityStartRequest): ActivityResult<ActivityRecord> {
            starts += request
            return ActivityResult.Failure(ActivityFailure.StorageUnavailable)
        }
        override suspend fun apply(command: ActivityCommand) = error("unexpected command")
        override suspend fun recover() = error("unexpected recovery")
        override suspend fun navigate(command: ActivityNavigationCommand): ActivityResult<ActivityNavigationState> {
            commands += command
            return ActivityResult.Failure(ActivityFailure.RevisionConflict)
        }
        override suspend fun create(record: ActivityRecord, started: ActivityEvent) = error("unused")
        override suspend fun commit(value: ActivityCommit) = error("unused")
        override suspend fun history(query: ActivityHistoryQuery) = error("unused")
        override suspend fun telemetry(activityId: String, query: TelemetryQuery) = error("unused")
        override suspend fun events(activityId: String, query: ActivityEventQuery) = error("unused")
        override suspend fun delete(id: String) = error("unused")
        override suspend fun reconcile() = error("unused")
        override suspend fun appliedCommand(activityId: String, commandId: String) = error("unused")
    }

    private class Routes : ActivityRouteRepository {
        val importStarted = CompletableDeferred<Unit>()
        var importGate: CompletableDeferred<Unit>? = null
        var importResult: ActivityResult<Unit> = ActivityResult.Success(Unit)
        val imports = mutableListOf<ActivityRoute>()
        var pages = 0
        val requested = CompletableDeferred<Unit>()
        val result = CompletableDeferred<ActivityResult<ActivityRoute>>()

        override suspend fun get(id: String): ActivityResult<ActivityRoute> {
            requested.complete(Unit)
            return withContext(NonCancellable) { result.await() }
        }

        override suspend fun routes(query: ActivityRouteQuery): ActivityResult<ActivityRoutePage> {
            pages++
            return ActivityResult.Success(ActivityRoutePage(emptyList(), null))
        }
        override suspend fun saveImported(routes: List<ActivityRoute>): ActivityResult<Unit> {
            importStarted.complete(Unit)
            importGate?.await()
            imports += routes
            return importResult
        }
        override suspend fun save(route: ActivityRoute, expectedRevision: Long?) = error("unused")
        override suspend fun derive(activityId: String, routeId: String) = error("unused")
        override suspend fun delete(id: String) = error("unused")
    }
}
