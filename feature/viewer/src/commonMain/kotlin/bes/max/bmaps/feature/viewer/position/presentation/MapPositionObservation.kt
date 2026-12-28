/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.position.presentation

import bes.max.bmaps.core.datastore.UserPreferences
import bes.max.bmaps.core.datastore.UserPreferencesRepository
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.projection.CoordinateTransformSession
import bes.max.bmaps.core.mapengine.projection.ProjTransformerFactory
import bes.max.bmaps.domain.mapbuilder.elevation.ElevationDiagnostics
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.OpenedPackage
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bmaps.feature.viewer.generated.resources.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class MapPositionObservation(
    private val id: PackageId,
    private val camera: StateFlow<MapCameraSnapshot?>,
    private val packages: PackageRepository,
    private val preferences: UserPreferencesRepository,
    private val transformers: ProjTransformerFactory,
    private val state: MutableStateFlow<MapPositionState>,
    scope: CoroutineScope,
    sessions: Mutex,
) {
    private val job = scope.launch(start = CoroutineStart.LAZY) {
        sessions.withLock { observe() }
    }

    fun matches(packageId: PackageId, source: StateFlow<MapCameraSnapshot?>) =
        id == packageId && camera === source

    fun start() {
        job.start()
    }

    fun cancel() {
        job.cancel()
    }

    private suspend fun observe() {
        ElevationDiagnostics.info("widget_start package=${id.value}")
        val coordinates = transformers.openSession()
        var opened: OpenedPackage? = null
        try {
            collectPositions(coordinates) {
                if (opened == null) {
                    when (val result = packages.open(id)) {
                        is PackageResult.Success -> {
                            opened = result.value
                            logOpened(result.value)
                        }
                        is PackageResult.Failure -> ElevationDiagnostics.error(
                            "widget_package_open package=${id.value} reason=${result.reason}",
                        )
                    }
                }
                opened
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            ElevationDiagnostics.error("widget_observation package=${id.value}", error)
            unavailable()
        } finally {
            close(coordinates, opened)
        }
    }

    private suspend fun collectPositions(
        coordinates: CoordinateTransformSession,
        open: suspend () -> OpenedPackage?,
    ) {
        var latest: MapPositionState? = null
        var lastSampleKind: String? = null
        requests()
            .onEach { request ->
                currentCoroutineContext().ensureActive()
                latest = request
                state.value = request
            }
            .buffer(Channel.CONFLATED)
            .collectLatest { request ->
                val point = request.coordinate ?: return@collectLatest
                try {
                    delay(120)
                    if (latest !== request) return@collectLatest
                    val result = coordinates.project(point, request.preferences)
                    currentCoroutineContext().ensureActive()
                    if (latest !== request) return@collectLatest
                    if (result != null) state.update { it.transformed(result) }
                    val session = open()
                    currentCoroutineContext().ensureActive()
                    if (latest !== request) return@collectLatest
                    if (session == null) return@collectLatest unavailable()
                    if (session.manifest.elevation == null) return@collectLatest
                    state.update { it.copy(sampling = true) }
                    val value = session.elevation(point.latitude, point.longitude)
                    currentCoroutineContext().ensureActive()
                    if (latest !== request) return@collectLatest
                    val kind = value::class.simpleName
                    if (kind != lastSampleKind) {
                        ElevationDiagnostics.info("widget_result package=${id.value} result=$value")
                        lastSampleKind = kind
                    }
                    state.update { it.copy(elevation = value, sampling = false) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (latest !== request) return@collectLatest
                    ElevationDiagnostics.error("widget_lookup package=${id.value}", error)
                    unavailable()
                }
            }
    }

    private suspend fun CoordinateTransformSession.project(
        point: GeographicCoordinate,
        preferences: UserPreferences?,
    ): TransformResult? {
        val system = preferences?.defaultCoordinateSystem ?: return null
        return transform(
            ProjectedCoordinate(point.longitude, point.latitude, CoordinateSystemId.Wgs84),
            CoordinateSystemId(system),
        )
    }

    private fun requests(): Flow<MapPositionState> {
        val settings = preferences.preferences.map<UserPreferences, UserPreferences?> { it }
            .catch { error ->
                if (error is CancellationException) throw error
                ElevationDiagnostics.error("preferences_read package=${id.value}", error)
                emit(null)
            }
        val center = camera.map { it?.let { snapshot -> snapshot.pyramid.coordinateAt(snapshot.viewport.center) } }
        return combine(center.distinctUntilChanged(), settings) { point, prefs ->
            MapPositionState(coordinate = point, preferences = prefs, preferenceError = prefs == null)
        }
    }

    private fun MapPositionState.transformed(result: TransformResult): MapPositionState = when (result) {
        is TransformResult.Success -> copy(displayCoordinate = result.coordinate, coordinateOperation = result.operation)
        TransformResult.UnsupportedCoordinateSystem -> copy(coordinateError = Res.string.position_coordinates_unsupported)
        TransformResult.OutsideCoverage -> copy(coordinateError = Res.string.position_transform_outside)
        TransformResult.MissingTransformationData -> copy(coordinateError = Res.string.position_transform_resources_missing)
        TransformResult.Failed -> copy(coordinateError = Res.string.position_transform_failed)
    }

    private fun logOpened(opened: OpenedPackage) {
        val manifest = opened.manifest
        ElevationDiagnostics.info(
            "package_opened package=${id.value} dataset=${manifest.elevationDataset} hasElevation=${manifest.elevation != null}",
        )
    }

    private fun unavailable() {
        state.update { it.copy(sampling = false, error = Res.string.position_elevation_unavailable) }
    }

    private suspend fun close(coordinates: CoordinateTransformSession, opened: OpenedPackage?) {
        withContext(NonCancellable) {
            try {
                coordinates.close()
            } catch (error: Exception) {
                ElevationDiagnostics.error("coordinate_session_close package=${id.value}", error)
            }
            try {
                opened?.close()
            } catch (error: Exception) {
                ElevationDiagnostics.error("widget_session_close package=${id.value}", error)
                if (job.isActive) state.update { it.copy(error = Res.string.viewer_close_error) }
            }
            ElevationDiagnostics.info("widget_stop package=${id.value}")
        }
    }
}
