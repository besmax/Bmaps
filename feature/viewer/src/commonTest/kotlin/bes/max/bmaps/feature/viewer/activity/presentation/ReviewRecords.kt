/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityEvent
import bes.max.bmaps.domain.activity.model.ActivityProfile
import bes.max.bmaps.domain.activity.model.ActivityRecord
import bes.max.bmaps.domain.activity.model.ActivityResult
import bes.max.bmaps.domain.activity.model.ActivityRoute
import bes.max.bmaps.domain.activity.model.ActivityStatistics
import bes.max.bmaps.domain.activity.model.ActivityStatus
import bes.max.bmaps.domain.activity.model.ActivityTime
import bes.max.bmaps.domain.activity.model.MeasurementPhase
import bes.max.bmaps.domain.activity.model.MeasurementSource
import bes.max.bmaps.domain.activity.model.MeasurementSourceKind
import bes.max.bmaps.domain.activity.model.SpeedMeasurement
import bes.max.bmaps.domain.activity.model.TelemetrySample
import bes.max.bmaps.domain.activity.navigation.ActivityPositionPage
import bes.max.bmaps.domain.activity.navigation.ActivityPositionQuery
import bes.max.bmaps.domain.activity.repository.ActivityCommit
import bes.max.bmaps.domain.activity.repository.ActivityEventPage
import bes.max.bmaps.domain.activity.repository.ActivityEventQuery
import bes.max.bmaps.domain.activity.repository.ActivityHistoryPage
import bes.max.bmaps.domain.activity.repository.ActivityHistoryQuery
import bes.max.bmaps.domain.activity.repository.ActivityRepository
import bes.max.bmaps.domain.activity.repository.TelemetryCursor
import bes.max.bmaps.domain.activity.repository.TelemetryPage
import bes.max.bmaps.domain.activity.repository.TelemetryQuery
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class ReviewRecords : ActivityRepository {
    private val started = ActivityTime(1000, 1000, "clock")
    private val finished = ActivityTime(3_601_000, 3_601_000, "clock")
    private var record = ActivityRecord("activity", 0, "generation", "Ride", ActivityProfile.ROAD_TRAVEL,
        ActivityStatus.COMPLETED, started, finished, finishedAt = finished, packageId = "map",
        statistics = ActivityStatistics(1000.0, 3_600_000, 1_800_000, 1_800_000, 0))
    var samples = listOf(sample("slow", 1.0), sample("fast", 10.0))
    val cursor = CompletableDeferred<Unit>()
    val mutation = CompletableDeferred<Unit>()
    var blockFirstSelection = false
    var failSelection = false
    var split = false
    var pauseExport = false
    val exportStarted = CompletableDeferred<Unit>()
    var deletions = 0

    private fun sample(id: String, speed: Double) = TelemetrySample(id,
        MeasurementSource("phone", MeasurementSourceKind.PHONE_LOCATION), started, started,
        MeasurementPhase.RECORDING, SpeedMeasurement(speed))
    override suspend fun get(id: String) = ActivityResult.Success(record.copy(id = id, name = id))
    override suspend fun commit(value: ActivityCommit): ActivityResult<ActivityRecord> {
        withContext(NonCancellable) { mutation.await() }
        record = value.record
        return ActivityResult.Success(record)
    }
    override suspend fun telemetry(activityId: String, query: TelemetryQuery): ActivityResult<TelemetryPage> {
        if (blockFirstSelection) {
            blockFirstSelection = false
            withContext(NonCancellable) { cursor.await() }
            if (failSelection) error("Late selection failure")
        }
        if (split) {
            val page = if (query.after == null) {
                TelemetryPage(samples.take(1), TelemetryCursor(1000, "phone", "slow"))
            } else TelemetryPage(samples.drop(1), null)
            return ActivityResult.Success(page)
        }
        return ActivityResult.Success(TelemetryPage(samples, null))
    }
    override suspend fun positions(activityId: String, query: ActivityPositionQuery) = ActivityResult.Success(ActivityPositionPage(emptyList(), null))
    override suspend fun events(activityId: String, query: ActivityEventQuery) = ActivityResult.Success(ActivityEventPage(emptyList(), null))
    override suspend fun delete(id: String): ActivityResult<Unit> {
        deletions++
        withContext(NonCancellable) { mutation.await() }
        return ActivityResult.Success(Unit)
    }
    override suspend fun history(query: ActivityHistoryQuery): ActivityResult<ActivityHistoryPage> = error("unused")
    override suspend fun navigationRoute(activityId: String): ActivityResult<ActivityRoute?> {
        exportStarted.complete(Unit)
        if (pauseExport) awaitCancellation()
        return ActivityResult.Success(null)
    }
    override suspend fun create(record: ActivityRecord, started: ActivityEvent): ActivityResult<ActivityRecord> = error("unused")
    override suspend fun reconcile(): ActivityResult<Unit> = error("unused")
    override suspend fun appliedCommand(activityId: String, commandId: String): ActivityResult<ActivityRecord?> = error("unused")
    override fun observeActive() = MutableStateFlow<ActivityRecord?>(null)
}
