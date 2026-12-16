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
| Mir · Stage 2 | [Native session and camera](../mir/README.md#headless-native-tests), [mobile bindings and samples](../mir/MOBILE.md) | Source implemented. Surface selection is provisional. The iOS simulator exceeded the moving-marker limit. Physical synchronization acceptance remains open. |
| Mir · Stage 3 | [Graphics prerequisites and lifecycle probes](../mir/GRAPHICS.md) | In progress. Device acceptance and graphics readiness remain open. |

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

Mir Stage 3, M18–M19. Claude and Gemini reviewed the changes sequentially. The pinned inputs and notices passed verification. The lifecycle test passed in Debug and Release. The Android sample packaged the probe entry points for four ABIs. On Honor ROD2-W09, Vulkan and GLES each completed surfaces, replace and reinit with 60 frame calls per phase. On the iPhone 17 Pro simulator with iOS 26, Metal completed all four phases. A simulated fatal callback left a reported-fatal marker and blocked the next probe with status 4. The iOS run preceded removal of a redundant renderFrame call that aborted in Debug. The simulator link warned that the ICU data object targets 18.5, above the 16.0 floor. Physical Metal, API 29 with bgfx, presented frame timing and owner acceptance remain pending.

From the repository root with the mobile tools on PATH and JAVA_HOME set to JDK 21, run the [clear-only scenarios](../mir/GRAPHICS.md#clear-only-lifecycle-probe) after these checks.

```sh
TMPDIR=/tmp python3 -B mir/verification/test_bgfx_dependencies.py --archives "$PWD/mir/build/deps" -v
python3 -B mir/verification/prepare_bgfx.py --check
for mode in Debug Release; do
    cmake -S mir -B "$WORK/$mode" -G Ninja -DCMAKE_BUILD_TYPE="$mode" -DMIR_BGFX_PROBE=ON
    cmake --build "$WORK/$mode" --target mir_probe_test mir_metal_probe_test --parallel 3
    ctest --test-dir "$WORK/$mode" -R 'mir_(metal_)?probe_test' --output-on-failure
done
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest :android-sample:assembleDebug --offline --console=plain --no-configuration-cache --max-workers=3
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:linkDebugFrameworkIosSimulatorArm64 --offline --console=plain --no-configuration-cache --max-workers=3
sh mir/iosApp/link.sh
```

Mir Stage 2, 2026-12-16. Sequential Claude and Gemini reviews ran after M09, M15 and M17. The standalone and composite smoke checks passed. Focused runs covered 11 native tests, 19 Kotlin session tests, five JNI tests, ten iOS simulator driver and linkage tests and 27 sample JVM tests. All four Android ABIs passed the [ELF and C linkage checks](../mir/MOBILE.md#host-verification). The interactive sample launched on Honor ROD2-W09 and on arm64 emulators with API 29 (4096-byte pages) and API 35 (16384-byte pages). Both emulators preserved the marker position across background and resume. The API 35 run preceded the final invalid-gesture filter. API 29 and Honor were rerun after it. The iOS sample launched on the iOS 26 simulator. The library deployment target is iOS 16.0. No iOS 16 or physical iPhone launch was verified. The [surface measurements](../mir/MOBILE.md#provisional-observations) cover diagnostic markers. They do not establish renderer pacing or end-to-end input latency.

From the repository root with JDK 21, Android SDK CMake and Ninja on PATH, use the [headless commands](../mir/README.md#headless-native-tests), [mobile checks](../mir/MOBILE.md#host-verification) and [sample tasks](../mir/MOBILE.md#surface-probes). Additional focused commands follow.

```sh
./gradlew -p mir -I "$PWD/mir/verification/bootstrap.init.gradle.kts" :mirStandaloneSmoke :mir-core:jvmTest --tests '*MirSessionTest' --offline --console=plain --no-configuration-cache --max-workers=2
./gradlew -I mir/verification/bootstrap.init.gradle.kts :mirCompositeSmoke --configure-on-demand --no-configuration-cache --offline --console=plain --max-workers=2
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest :android-sample:assembleDebug --continue :mir-sample:compileKotlinIosSimulatorArm64 :mir-sample:compileKotlinIosArm64 --offline --console=plain --no-configuration-cache --max-workers=3
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true -Pmir.jniHostDir="$JNI_DIR" :mir-core:jvmTest --tests "*AndroidMirDriverTest" --tests "*MirSessionTest" :mir-sample:jvmTest --continue --offline --console=plain --no-configuration-cache --max-workers=3
xcrun simctl spawn "$SIMULATOR_UDID" "$TEST_BINARY" --ktest_filter='*IosMirDriverTest*:*MirNativeLinkageTest*'
```

Set `JNI_DIR` to the absolute path of the host JNI build. The simulator command used a temporary copy of the linked `iosSimulatorArm64/debugTest/test.kexe` as `TEST_BINARY`. The workspace path was inaccessible to the simulator.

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
