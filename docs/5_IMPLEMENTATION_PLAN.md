# Bmaps implementation plan

## Current implementation status

| Phase | Available in the application or repository | Limits and open work |
| --- | --- | --- |
| 0 · Build | Android application convention, shared iOS framework, Room and Metro conventions | [Release signing and CI](#release-infrastructure) |
| 1–2 · Foundation | [Package contracts](6_CONTRACTS_AND_PACKAGE_FORMAT.md), [navigation and settings](7_FEATURE_SHELL.md) | [Host and device coverage](23_CI_CD.md#test-jobs) |
| 3A–3D · Constructor | [Providers and keys](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md), [raster renderer](9_MAP_ENGINE.md), area and zoom selection | [Temporary debug permissions](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) |
| 4–5 · Offline maps | [MBTiles storage and recovery](11_PACKAGE_STORAGE.md), [resumable downloads](12_DOWNLOAD_PIPELINE.md) | [Offline finalization](KNOWN_ISSUES.md#bm-03) |
| 6–7 · Library and viewer | [Search, favourites, verification](13_LIBRARY_AND_OFFLINE_VIEWER.md), [layer controls](14_RASTER_LAYER_COMPOSITION.md) | [Cyrillic search](KNOWN_ISSUES.md#bm-04) |
| 8 · Map objects | [Editing, clustering, GeoJSON and GPX](15_ANNOTATIONS_AND_GEOJSON.md) | Raster basemaps with vector overlays |
| 9 · Coordinates and relief | [DEM downloads](16_ELEVATION_DOWNLOADS.md), [sampling](17_ELEVATION_READER.md), [relief layers](21_ELEVATION_COLOR_LAYERS.md), [offline PROJ](9_MAP_ENGINE.md#phase-9-proj-integration--2026-09-29) | Single-band DEM subset, no grid-dependent CRS operations |
| 10 · Transfer | [Native sharing, package export and import, standalone MBTiles import](19_PACKAGE_TRANSFER.md) | Version 1 archives, up to 32 GB of payload |
| Location and activities | [Location](20_CURRENT_LOCATION.md), phone recording, route guidance, activity review and export | [Interface limits](22_TRACK_MODE_AND_TELEMETRY.md#interface-limits), [Apple Watch prototypes only](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence) |
| 11 · Distribution | Release shrinking, packaged notices and [PR test workflow](23_CI_CD.md) | Production signing and dependency notice inventory |
| Mir · Stage 1 | [Independent host fixtures and replay](../mir/README.md), [MapComposeMP diagnostic](../benchmarks/mir/README.md) | Physical baseline pending. MapComposeMP remains the production renderer. |

This table describes the source tree. The [roadmap](ROADMAP.md) lists planned features. The [issue register](KNOWN_ISSUES.md) distinguishes reports, observed test failures and risks identified in code. The [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) is disabled across the application. Device storage and transfer limits still apply.

## Release infrastructure

The [Android application convention](../build-logic/src/main/kotlin/app.android.application.gradle.kts) owns the packaging NDK, shrinking and optimization. The [Android host](../androidApp/build.gradle.kts) selects the debug signing configuration even for release builds. Distribution requires a production signing configuration and a complete third-party notice inventory. Follow the [release procedure](18_LICENSING_AND_PROVENANCE.md#signed-release-procedure).

[Bmaps CI](23_CI_CD.md#test-jobs) defines quality, host, native DEM, Android emulator and iOS simulator jobs. Distribution remains separate from PR testing.

## Recorded results

These are results from individual development runs. Counts overlap across runs. [Activity-specific results](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence) are maintained separately.

| Scope | Recorded result |
| --- | --- |
| Package contracts | [10 host tests and platform compilation](6_CONTRACTS_AND_PACKAGE_FORMAT.md#verification) passed. |
| Map engine, 2026-09-09 | Nine tests passed on each of Android host and iOS simulator. The iPhone 17 Pro simulator displayed the PNG/JPEG fixture. |
| Elevation and storage | One run passed 47 tests including iOS elevation persistence and recovery. A later run passed 60 tests including seven iOS storage tests. |
| [Clustering and editing](15_ANNOTATIONS_AND_GEOJSON.md#compact-map-object-clustering), 2026-10-19 | 15 clustering and seven editor host tests passed. |
| Map-builder package organization, 2026-10-20 | 102 selected host tests passed across map-builder (62), constructor (9), library (3) and viewer (28). |
| Full Android host run, 2026-12-13, `8afd11d` | 300 of 305 passed, five failed, zero skipped. [BM-02](KNOWN_ISSUES.md#bm-02), [BM-05](KNOWN_ISSUES.md#bm-05), [BM-06](KNOWN_ISSUES.md#bm-06) and [BM-07](KNOWN_ISSUES.md#bm-07) identify the cases. |
| Focused host run, 2026-12-14 | 51 tests passed covering location selection, provider contracts and networking, viewer annotations and shell navigation. The three annotation suites passed five additional runs with `--rerun`. See [CI fixes](KNOWN_ISSUES.md#ci-fixes). |

On 2026-12-13 Gradle listed 18 `testAndroidHostTest` and three `testDebugUnitTest` tasks. All 21 ran or reported `NO-SOURCE`. Thirteen modules produced XML reports. The Android app exposes only Debug unit tests. The [native DEM suite](17_ELEVATION_READER.md#reader-tests-and-measurements) and its 512 MiB random-access case passed in Debug and with AddressSanitizer and UndefinedBehaviorSanitizer. All 17 documentation checker tests passed.

Mir Stage 1, 2026-12-16. The standalone and composite [smoke checks](../mir/README.md) passed, including an isolated Mir export without Android SDK environment variables. Eleven JVM fixture and replay tests and 23 Python baseline and budget tests passed. The [frozen thresholds](../mir/README.md#m05-frozen-budgets) are owner-approved. The [API 36 diagnostic](../benchmarks/mir/README.md) records the failed Espresso instrumentation and the separate ADB capture. Physical acceptance remains pending.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -p mir :mir-test-support:test --tests '*RasterFixture*' --tests '*Replay*' --offline --console=plain
python3 -B -m unittest discover -s scripts -p 'test_mir*.py'
python3 -B mir/verification/check_budgets.py
```

The focused map-builder run used the following command.

```sh
./gradlew :domain:map-builder:testAndroidHostTest --tests 'bes.max.bmaps.domain.mapbuilder.*' :feature:constructor:testAndroidHostTest --tests '*MapSaveSettingsTest' --tests '*DownloadValidationTest' :feature:library:testAndroidHostTest --tests '*PackageVerificationViewModelTest' :feature:viewer:testAndroidHostTest --tests '*Annotation*Test' --tests '*MapObjectsViewModelTest' --tests '*Elevation*Test'
```

The full host run used `./gradlew testAndroidHostTest testDebugUnitTest --continue --rerun-tasks --console=plain`. See the [verification policy](../AGENTS.md#verification-policy) for execution responsibilities.
