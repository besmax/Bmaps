# Known issues

Use the identifiers below in reports and fixes. A report describes an observed symptom. A code risk describes a path that can produce a problem. Host failures describe the named tests and their environment. The [implementation overview](5_IMPLEMENTATION_PLAN.md#current-implementation-status) tracks feature scope and release work.

## Open issues

| ID | Area | Evidence |
| --- | --- | --- |
| [BM-01](#bm-01) | Completed activity disappears | Owner report, potential data loss |
| [BM-03](#bm-03) | Local finalization waits for connectivity | Scheduler code risk |
| [BM-04](#bm-04) | Cyrillic search misses case variants | SQL risk and local SQLite example |
| [BM-13](#bm-13) | Slow first overview on large offline vector maps | Observed on CPH2645 |

## BM-01

**Completed activity disappears from history.** Finish a recording without a planned route, then start a second activity using the resulting map route. The owner reported that the first entry disappeared and stayed absent after restart. The 2026-12-13 host run passed `TrackViewModelTest.followingRouteAfterFreeRecordingCreatesAnotherActivityIdentity`. It establishes distinct start IDs only. The underlying record and samples may still exist.

Compare the first activity ID and samples in the authoritative store with the Room projection and completed-only list before and after reopening. [ActivityStorageScenarios](../domain/activity/src/commonTest/kotlin/bes/max/bmaps/domain/activity/repository/ActivityStorageScenarios.kt) contains `followingRecordedRoutePreservesBothActivitiesAfterReopen`. Its package route store is a test double. The [storage contract](22_TRACK_MODE_AND_TELEMETRY.md#812-map-owned-route-storage) explains the separate map asset.

The [iOS simulator run](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444497) passed the reopen scenario at `2b50685`. The owner report concerns the full application.

## BM-03

**Local finalization can wait for connectivity.** Interrupt a download after all required assets are committed and request Restore offline. [DownloadRunner](../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/DownloadRunner.kt) can finalize locally. [AndroidDownloadScheduler](../domain/map-builder/src/androidMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/AndroidDownloadScheduler.kt) requires a connected network for every worker. [IosDownloadScheduler](../domain/map-builder/src/iosMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/IosDownloadScheduler.kt) sets the requirement on background requests only. A complete staged package should be able to finish without fetching tiles or a DEM.

## BM-04

**Case-insensitive Cyrillic search can miss results.** [PackageDatabase](../core/database/src/commonMain/kotlin/bes/max/bmaps/core/database/PackageDatabase.kt) and [ActivityCatalog](../core/database/src/commonMain/kotlin/bes/max/bmaps/core/database/ActivityCatalog.kt) use `instr(lower(name), lower(:name))`. In local Python SQLite this expression returned zero for `Карелия` and `карелия`, and one for `Map` and `map`. The app uses bundled SQLite. The expected behavior is consistent matching across case variants, including paginated maps, activities and routes.


## BM-13

The [Android opening check](5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance) now reaches full coverage without gestures. Building the first overview still takes several seconds. Open a large saved map at minimum zoom with automatic levels and a 33 × 34 base grid of 512 px tiles. Observe the first visible tile, coverage at the center and completion across the entire footprint. Repeat after zooming in and back out, reopening and changing the palette.

The [scale experiment](../benchmarks/mir/README.md#cph2645-opening-scale-experiment) bypassed overview generation at a closer starting camera. Zooming out still requires the overview. Profile source reads, vector decoding, rasterization, downsampling and upload separately before choosing an optimization. Compare cold and warm runs with the same package and camera. Preserve [overview budgets](9_MAP_ENGINE.md#raster-api-and-engine-limits), edge clipping, cancellation and responsiveness to early gestures. The cost breakdown is unknown.

## CI fixes

The [PR checks](https://github.com/besmax/Bmaps/pull/4/checks) report execution results for each revision. The [previous run](https://github.com/besmax/Bmaps/actions/runs/49215287502) at `4d4d93f` reproduced BM-09 through BM-11 on both mobile platforms.

### BM-02

**Provider permissions.** The [registry](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) separates the temporary development override from production defaults. Contract tests exercise both configurations. Remove the override after reviewing provider permissions before release.

### BM-06

**SQLite initialization in Robolectric.** The [Android app test convention](../build-logic/src/main/kotlin/app.android.ui-test.gradle.kts) supplies the host native library from the matching JVM artifact. The shell test can initialize activity storage and exercise navigation and theme persistence.

### BM-07

**Location rollback test.** The selector accepts a monotonic clock. The test controls elapsed time independently of wall time and checks both ordering and expiration.

### BM-08

**Viewer test dispatcher lifetime.** The [original Ubuntu failure](https://github.com/besmax/Bmaps/actions/runs/49147674342/job/151187309163) moved between callout and map-object tests. The [test owner](../feature/viewer/src/commonTest/kotlin/bes/max/bmaps/feature/viewer/annotations/presentation/AnnotationTestOwner.kt) clears the ViewModel and joins its scope before resetting the main dispatcher. All 15 annotation tests passed in five consecutive focused JVM runs.

### BM-09

**SQLite snapshot open failure.** [SqliteSnapshotScenario](../core/storage/src/commonTest/kotlin/bes/max/bmaps/core/storage/SqliteSnapshotScenario.kt) resolves the temporary directory before opening files, as package storage does. The reader keeps `SQLITE_OPEN_NOFOLLOW` and the test checks committed WAL data and isolation from later writes.

### BM-10

**Map-owned route deletion.** The [repository](../domain/activity/src/commonMain/kotlin/bes/max/bmaps/domain/activity/repository/LocalActivityRouteRepository.kt) previously reported failure after removing an imported route because its private row was absent. The [storage contract](22_TRACK_MODE_AND_TELEMETRY.md#812-map-owned-route-storage) explains which rows are optional. The scenarios cover imported and derived routes, repeat deletion, replacement and snapshot retention.

### BM-11

**Saved layer size assertion.** [PackageStorageScenarios](../domain/map-builder/src/commonTest/kotlin/bes/max/bmaps/domain/mapbuilder/repository/PackageStorageScenarios.kt) preserves the initial oversized tile when filling the remaining keys and checks its layer after reopening. The [application limit](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) remains disabled.

### BM-12

**Raster map navigation.** [RasterMapChecks](../androidApp/src/sharedTest/kotlin/bes/max/bmaps/RasterMapChecks.kt) selects the Back icon by its accessibility description and checks the intermediate constructor destination before returning to the library.

## Resolved issues

### BM-05

**Closed 2026-12-13.** Two [start picker tests](../feature/viewer/src/commonTest/kotlin/bes/max/bmaps/feature/viewer/activity/presentation/TrackStartPickingTest.kt) used a 216° longitude difference for ordinary horizontal edges. Those fixtures now stay below 180°. The crossing test compares cumulative distances in segment order because the picker ranks candidates by screen distance. A separate regression case retains the 216° edge to enforce the [date-line rule](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui). All four [focused tests](22_TRACK_MODE_AND_TELEMETRY.md#recorded-results) passed.

## Full host run before the BM-05 fix

On 2026-12-13 the [full Android host run](5_IMPLEMENTATION_PLAN.md#recorded-results) at `8afd11d` reproduced the same five failures across four issues. The subsequent [focused picker run](22_TRACK_MODE_AND_TELEMETRY.md#recorded-results) closed BM-05. The table preserves the original full-run counts. BM-01 remains an owner report. BM-03 and BM-04 remain code risks.

| Module | Passed / total | Failing cases |
| --- | --- | --- |
| `core:location` | 18 / 19 | [BM-07](#bm-07) |
| `domain:providers` | 17 / 18 | [BM-02](#bm-02) |
| `feature:viewer` | 73 / 75 | [BM-05](#bm-05) × 2 |
| `androidApp` | 2 / 3 | [BM-06](#bm-06) |
| Nine other modules with tests | 190 / 190 | None |
