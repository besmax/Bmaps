# Known issues

Use the identifiers below in reports and fixes. A report describes an observed symptom. A code risk describes a path that can produce a problem. Host failures describe the named tests and their environment. The [implementation overview](5_IMPLEMENTATION_PLAN.md#current-implementation-status) tracks feature scope and release work.

## Full host run before the BM-05 fix

On 2026-12-13 the [full Android host run](5_IMPLEMENTATION_PLAN.md#recorded-results) at `8afd11d` reproduced the same five failures across four issues. The subsequent [focused picker run](22_TRACK_MODE_AND_TELEMETRY.md#recorded-results) closed BM-05. The table preserves the original full-run counts. BM-01 remains an owner report. BM-03 and BM-04 remain code risks.

| Module | Passed / total | Failing cases |
| --- | --- | --- |
| `core:location` | 18 / 19 | [BM-07](#bm-07) |
| `domain:providers` | 17 / 18 | [BM-02](#bm-02) |
| `feature:viewer` | 73 / 75 | [BM-05](#bm-05) × 2 |
| `androidApp` | 2 / 3 | [BM-06](#bm-06) |
| Nine other modules with tests | 190 / 190 | None |

## Open issues

| ID | Area | Evidence |
| --- | --- | --- |
| [BM-01](#bm-01) | Completed activity disappears | Owner report, potential data loss |
| [BM-02](#bm-02) | OSM offline permission mismatch | Configuration and host failure |
| [BM-03](#bm-03) | Local finalization waits for connectivity | Scheduler code risk |
| [BM-04](#bm-04) | Cyrillic search misses case variants | SQL risk and local SQLite example |
| [BM-06](#bm-06) | Shell navigation test stops at SQLite initialization | Host environment failure |
| [BM-07](#bm-07) | Wall-clock rollback test invokes Android time API | Host environment failure |
| [BM-08](#bm-08) | Viewer tests encounter an unset main dispatcher | Linux host failure |
| [BM-09](#bm-09) | SQLite snapshot cannot open the source database | iOS simulator failure |
| [BM-10](#bm-10) | Route deletion fails in the snapshot scenario | iOS simulator failure |
| [BM-11](#bm-11) | Saved layer size assertion fails | iOS simulator failure |
| [BM-12](#bm-12) | Raster map navigation cannot find Back | Android emulator failure |

## BM-01

**Completed activity disappears from history.** Finish a recording without a planned route, then start a second activity using the resulting map route. The owner reported that the first entry disappeared and stayed absent after restart. The 2026-12-13 host run passed `TrackViewModelTest.followingRouteAfterFreeRecordingCreatesAnotherActivityIdentity`. It establishes distinct start IDs only. The underlying record and samples may still exist.

Compare the first activity ID and samples in the authoritative store with the Room projection and completed-only list before and after reopening. [ActivityStorageScenarios](../domain/activity/src/commonTest/kotlin/bes/max/bmaps/domain/activity/repository/ActivityStorageScenarios.kt) contains `followingRecordedRoutePreservesBothActivitiesAfterReopen`. Its package route store is a test double. The [storage contract](22_TRACK_MODE_AND_TELEMETRY.md#812-map-owned-route-storage) explains the separate map asset.

The [iOS simulator run](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444497) passed the reopen scenario at `2b50685`. The owner report concerns the full application.

## BM-02

**Development OSM permission differs from the production expectation.** [BuiltInProviders](../domain/providers/src/commonMain/kotlin/bes/max/bmaps/domain/providers/BuiltInProviders.kt) allows WorldStreetMap downloads by owner decision. `ProviderContractsTest.osmandDoesNotInheritPublicOsmDownloadPolicy` expects `PROHIBITED`. Keep the separate OsmAndHd override when applying the production restriction. See [provider configuration](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability).

## BM-03

**Local finalization can wait for connectivity.** Interrupt a download after all required assets are committed and request Restore offline. [DownloadRunner](../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/DownloadRunner.kt) can finalize locally. [AndroidDownloadScheduler](../domain/map-builder/src/androidMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/AndroidDownloadScheduler.kt) requires a connected network for every worker. [IosDownloadScheduler](../domain/map-builder/src/iosMain/kotlin/bes/max/bmaps/domain/mapbuilder/download/IosDownloadScheduler.kt) sets the requirement on background requests only. A complete staged package should be able to finish without fetching tiles or a DEM.

## BM-04

**Case-insensitive Cyrillic search can miss results.** [PackageDatabase](../core/database/src/commonMain/kotlin/bes/max/bmaps/core/database/PackageDatabase.kt) and [ActivityCatalog](../core/database/src/commonMain/kotlin/bes/max/bmaps/core/database/ActivityCatalog.kt) use `instr(lower(name), lower(:name))`. In local Python SQLite this expression returned zero for `Карелия` and `карелия`, and one for `Map` and `map`. The app uses bundled SQLite. The expected behavior is consistent matching across case variants, including paginated maps, activities and routes.

## BM-06

**SQLite initialization blocks shell navigation tests.** `ShellNavigationHostTest.settingsApplyImmediatelyAndSurviveRecreationAndBack` stops during activity-session initialization with `UnsatisfiedLinkError: no sqliteJni in java.library.path`. A temporary activity storage host wrapper encountered the same error and was removed. The stack reaches `SpatialSql.open` at line 62 through `ActivityFileStorage.access` at line 46, before navigation assertions.

## BM-07

**The location rollback host test reaches an Android clock.** `LocationFixSelectionTest.nativeMonotonicFixesRemainFreshAndOrderedAfterWallClockRollback` encounters an unmocked `elapsedRealtime` call. The exception occurs at `LocationFixSelectionTest.kt:21` via `AndroidLocation.kt:204`, before the first assertion. The test needs a controllable monotonic clock to exercise [fix selection](20_CURRENT_LOCATION.md#ownership-and-contracts) across a wall-clock change.

## BM-08

**Viewer tests encounter an unset main dispatcher.** The [Ubuntu host job at `8e49ac5`](https://github.com/besmax/Bmaps/actions/runs/49147674342/job/151187309163) passed 301 of 306 tests. Alongside BM-02, BM-06 and BM-07, `CalloutLocationViewModelTest.unsupportedPreferenceDoesNotDisplayWgs84AndSelectionClearsPreviousPoint` reported access to an unset `Dispatchers.Main`. Then `MapObjectsViewModelTest.routeCalloutUsesTapAndEditingPreservesFullGeometryAndSourceData` reported `UncaughtExceptionsBeforeTest` with the same dispatcher error. Check whether background work outlives the test dispatcher before treating these as separate failures. All four picker tests for BM-05 passed.

The [next Ubuntu job](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444354) passed 302 of 306 tests. The callout test failed again and the map objects test passed.

## BM-09

**SQLite snapshot cannot open the source database.** In the [iOS simulator job](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444497), `SqliteSnapshotTest.includesCommittedWal` failed with SQLite error 14 at [SqliteSnapshot.kt](../core/storage/src/commonMain/kotlin/bes/max/bmaps/core/storage/SqliteSnapshot.kt) when reopening the source read-only with `SQLITE_OPEN_NOFOLLOW`. The failure precedes `VACUUM INTO` and the WAL content check.

## BM-10

**Route deletion fails in the snapshot scenario.** The [iOS simulator job](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444497) reached `f.routes.delete(source.id)` in [routeSnapshotsAndImportRollback](../domain/activity/src/commonTest/kotlin/bes/max/bmaps/domain/activity/repository/ActivityStorageScenarios.kt) after both import rollback assertions passed. The repository returned `ActivityResult.Failure` while the activity was still active. The scenario expects success and then checks the saved snapshot after reopening.

## BM-11

**Saved layer size assertion fails.** In the [iOS simulator job](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151189444497), [eachLayerHasItsOwnLimitAndElevationIsExcluded](../domain/map-builder/src/commonTest/kotlin/bes/max/bmaps/domain/mapbuilder/repository/PackageStorageScenarios.kt) successfully wrote a 300,000-byte tile. The fixture then wrote smaller tiles including the same key. After reopening, no individual layer exceeded the fixture's 262,144-byte threshold. The [application limit](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) remains disabled.

## BM-12

**Raster map navigation cannot find Back.** In the [Android API 35 job](https://github.com/besmax/Bmaps/actions/runs/49148408491/job/151204581011), [RasterMapChecks](../androidApp/src/sharedTest/kotlin/bes/max/bmaps/RasterMapChecks.kt) passed the fixture pixel checks before and after recreation. The next click failed because the Compose tree had no node matching `onNodeWithText("Back")`.

## Resolved issues

### BM-05

**Closed 2026-12-13.** Two [start picker tests](../feature/viewer/src/commonTest/kotlin/bes/max/bmaps/feature/viewer/activity/presentation/TrackStartPickingTest.kt) used a 216° longitude difference for ordinary horizontal edges. Those fixtures now stay below 180°. The crossing test compares cumulative distances in segment order because the picker ranks candidates by screen distance. A separate regression case retains the 216° edge to enforce the [date-line rule](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui). All four [focused tests](22_TRACK_MODE_AND_TELEMETRY.md#recorded-results) passed.
