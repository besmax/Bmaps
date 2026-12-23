# Bmaps implementation plan

## Current implementation status

| Phase | Available in the application or repository | Limits and open work |
| --- | --- | --- |
| 0 · Build | Android application convention, shared iOS framework, Room and Metro conventions | [Release signing and CI](#release-infrastructure) |
| 1–2 · Foundation | [Package contracts](6_CONTRACTS_AND_PACKAGE_FORMAT.md), [navigation and settings](7_FEATURE_SHELL.md) | [Host and device coverage](23_CI_CD.md#test-jobs) |
| 3A–3D · Constructor | [Providers and keys](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md), [raster renderer](9_MAP_ENGINE.md), area and zoom selection | [Shared offline download behavior](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) |
| 4–5 · Offline maps | [MBTiles storage and recovery](11_PACKAGE_STORAGE.md), [resumable downloads](12_DOWNLOAD_PIPELINE.md) | [Offline finalization](KNOWN_ISSUES.md#bm-03) |
| 6–7 · Library and viewer | [Search, favourites, verification](13_LIBRARY_AND_OFFLINE_VIEWER.md), [layer controls](14_RASTER_LAYER_COMPOSITION.md) | [Cyrillic search](KNOWN_ISSUES.md#bm-04) |
| 8 · Map objects | [Editing, clustering, GeoJSON and GPX](15_ANNOTATIONS_AND_GEOJSON.md) | Raster basemaps with vector overlays |
| 9 · Coordinates and relief | [DEM downloads](16_ELEVATION_DOWNLOADS.md), [sampling](17_ELEVATION_READER.md), [relief layers](21_ELEVATION_COLOR_LAYERS.md), [offline PROJ](9_MAP_ENGINE.md#phase-9-proj-integration--2026-09-29) | Single-band DEM subset, no grid-dependent CRS operations |
| 10 · Transfer | [Native sharing, package export and import, standalone MBTiles import](19_PACKAGE_TRANSFER.md) | Version 1 archives, up to 32 GB of payload |
| Location and activities | [Location](20_CURRENT_LOCATION.md), phone recording, route guidance, activity review and export | [Interface limits](22_TRACK_MODE_AND_TELEMETRY.md#interface-limits), [Apple Watch prototypes only](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence) |
| 11 · Distribution | Release shrinking, packaged notices and [PR test workflow](23_CI_CD.md) | Production signing and dependency notice inventory |
| Mir · Stage 1 | [Independent host fixtures and replay](../mir/README.md), [MapComposeMP diagnostic](../benchmarks/mir/README.md) | Physical baseline pending. MapComposeMP remained the production renderer. |
| Mir · Stage 2 | [Native session and camera](../mir/README.md#headless-native-tests), [mobile bindings and samples](../mir/MOBILE.md) | Source implemented. Surface selection is provisional. The iOS simulator exceeded the moving-marker limit. Physical synchronization acceptance remains open. |
| Mir · Stage 3 and 3.1 | [Graphics gate](#mir-graphics-evidence) | M18–M28 and S1–S11 probes implemented. Live overlay drift exceeds the limit. GPU upload counts, dense device rendering and frame-by-frame handoff remain open. M28 accepted with exceptions for Stage 4. |
| Mir · Stage 4 | [Raster evidence](#mir-raster-evidence) | M29–M44 raster, overlays, geometry and publication checks. Owner accepted M40 for marker development with outstanding measurements. [Marker evidence](#mir-marker-evidence). |
| Mir · Stage 5 | [Integration and stability](#mir-integration-and-stability) | Mir is the application renderer. Final migration acceptance is pending. |
| Mir · Stages 7–7.2 | [Vector rendering and acceptance](#vector-rendering-and-acceptance) | CPU rendering ships by default. Indexed remains experimental. Stage 7.2.12 closed with the owner’s decision to retain CPU. |
| Mir · Stage 7.3 | [Motion and streaming](#motion-and-streaming) | In progress. Adaptive startup is the default across tile types. Adaptive inertia remains opt-in in Mir Lab. |
| Mir · Stage 8 | [Map graphics](#map-graphics) | M78d–g implemented. Styled tracks, composition, density, comparison and relief have Lab examples. Device acceptance remains partial. |
| Mir · Stage 9 | [Perspective camera](#perspective-camera) | Optional offline viewer tilt. Perspective, terrain, buildings and flyovers in Mir Lab. Device acceptance remains open. |
| Mir · Stage 9.1 | [Rendering ownership and correctness](#rendering-ownership-and-correctness) | Merged in PR #12. Stream migration remains conditional. |
| Mir · Stage 10 | [Mir distribution](#mir-distribution) | M79 local preview rehearsed. Release acceptance pending. |

This table describes the source tree. The [roadmap](ROADMAP.md) lists planned features. The [issue register](KNOWN_ISSUES.md) distinguishes reports, observed test failures and risks identified in code. The [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) is disabled across the application. Device storage and transfer limits still apply.

## Release infrastructure

The [Android application convention](../build-logic/src/main/kotlin/app.android.application.gradle.kts) owns the packaging NDK, shrinking and optimization. The [Android host](../androidApp/build.gradle.kts) selects the debug signing configuration even for release builds. Distribution requires a production signing configuration and a complete third-party notice inventory. Follow the [release procedure](18_LICENSING_AND_PROVENANCE.md#signed-release-procedure).

[Bmaps CI](23_CI_CD.md#test-jobs) includes an isolated Mir distribution check on full runs. Signing and remote publication remain outside PR testing.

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

### Mir graphics evidence

Mir Stage 3, M18–M28, 2026-12-16. The standalone sample reached the [graphics gate](../mir/GRAPHICS.md#graphics-acceptance). The owner accepted the [hybrid marker architecture](plans/NATIVE_MAP_RENDERER.md#marker-api-proposal). The owner accepted the sample evidence for Stage 4 under the [M28 exceptions](../mir/GRAPHICS.md#graphics-acceptance). The default Bmaps renderer is unchanged. Claude Opus and Gemini Neon High reviewed M19, M25, M26 and M28 sequentially. Device captures preceded the final recovery fixes. Android host tests subsequently verified fresh display confirmation after resize, stale motion recovery, terminal faults, deferred stop and failed persistence.

**Lifecycle and recovery.** The pinned inputs and notices passed verification. Five native and Metal host checks passed in both Debug and Release. On Honor ROD2-W09 (Android 16), Vulkan and GLES each completed the M19 surfaces, replace and reinit cases with 60 frame calls per phase. On the iPhone 17 Pro simulator with iOS 26, Metal completed all four phases. A simulated fatal callback blocked the next probe with status 4. The API 29 emulator also blocked a second launch after the explicit GLES loss probe. No deliberate device crashes were run on Honor.

The API 29 emulator ran automatic, forced Vulkan, forced GLES and injected fallback modes. An ordinary process stop preserved Vulkan eligibility. Injecting a matching fatal token before restart moved Vulkan to GLES and a second matching token selected the safe sample. Manual safe mode survived restart and reset on API 29 and the iOS simulator. Host faults exercised delayed attribution, stale submissions, deduplication, bounded retries and failed teardown. Real delayed native crashes after presentation, system exit correlation on Android 30+, repeated driver crashes and OS memory pressure remain unverified.

**Reference frames.** Honor [Vulkan](../benchmarks/mir/graphics/vulkan.png), [forced GLES](../benchmarks/mir/graphics/gles.png) and [injected fallback](../benchmarks/mir/graphics/fallback.png) produced identical decoded RGBA pixels in the central 1920 × 2600 crop. The [Metal simulator](../benchmarks/mir/graphics/metal.png) shows a different viewport. Both Honor panes passed eight pixel comparisons covering taps, border rejection, resize and reattachment. The surface count changed from two to one and back for each detach. Both simulator layers acquired 300 drawables without size mismatches in the dual run. iOS touch and reattachment were checked with host doubles. Physical Metal remains untested.

**Overlay drift.** Four display captures per motion and candidate gave the following maximum center distances in physical pixels. Use the mean pixel coordinates for each marker, with 8-bit RGB thresholds of R ≤ 136 and G,B ≥ 224 for cyan and G ≤ 136 and R,B ≥ 224 for magenta. A missing marker fails the check. These short probes do not establish percentile compliance.

| Device and mode | Pan | Zoom | Rotation | Combined |
| --- | ---: | ---: | ---: | ---: |
| Honor Vulkan SurfaceView | 0.16 | 0.34 | 1.43 | 17.63 |
| Honor GLES SurfaceView | 0.31 | 1.67 | 1.45 | 0.31 |
| Honor Vulkan TextureView | 18.12 | 2.17 | 0.22 | 18.89 |
| Honor GLES TextureView | 18.05 | 1.64 | 1.38 | 19.57 |
| Simulator Metal transaction | 17.36 | 1.76 | 1.26 | 18.89 |
| Simulator Metal ordinary | 33.39 | 1.93 | 2.68 | 32.77 |

Vulkan now requests one frame in flight. Its previous SurfaceView combined maximum was 35.45 px. Both Vulkan modes and both simulator modes still exceed the 5 px limit. Honor also exercised inset, pause, exit and reopen on TextureView. No physical surface choice is final.

**Timing.** The single-threaded GLES SurfaceView probe on Honor matched synthetic callback times to EGL display timestamps. Peak overlap counts confirmed input-to-display intervals outstanding at once. This gives a lower bound on outstanding samples. Swapchain depth requires separate measurement. The Vulkan SurfaceFlinger query returned a refresh period without usable frame pairs. TextureView and the simulator supplied no attributable presentation times. Physical input delivery, complete pacing, buffering on other backends and M04 comparisons remain open.

| Motion | Matched | p50 ms | p95 ms | p99 ms | Peak overlap |
| --- | ---: | ---: | ---: | ---: | ---: |
| Pan | 314 | 42.96 | 43.92 | 44.11 | 4 |
| Zoom | 326 | 26.85 | 43.83 | 44.11 | 4 |
| Rotation | 354 | 26.35 | 27.32 | 28.91 | 3 |
| Combined | 341 | 42.94 | 43.86 | 44.09 | 3 |

**Stage 3.1 marker experiments.** The [revision probes](../mir/GRAPHICS.md#motion-revision-probes) sampled four screenshots per motion, four motions per configuration, on Honor Android 16 SurfaceView and the iPhone 17 Pro iOS 26 simulator in Metal transaction mode. Each cell below shows maximum ring displacement in physical pixels and the number of matching Compose and GPU revisions out of 16. The GPU control measures two shapes drawn together. Its revision comparison still includes the separate Compose strip.

| Path | Honor Vulkan | Honor GLES | Simulator Metal | GLES median / p95 ms |
| --- | ---: | ---: | ---: | ---: |
| Live Compose | 21.153 · 4 | 32.718 · 7 | 18.825 · 0 | 43.04 / 43.88 |
| GPU marker | 0.348 · 3 | 0.406 · 8 | 0.287 · 0 | 42.67 / 43.92 |
| Current Compose ring, map delayed one sample | 1.334 · 14 | 19.936 · 7 | 0.384 · 16 | 59.97 / 60.34 |

Latency uses the 16 matched synthetic input and EGL display timestamps per row, with nearest-rank p95. No corresponding Vulkan or simulator display latency was available. With delayed map submission the ring remained in Compose. Compose led in four GLES captures and lagged in five. It lagged twice on Vulkan and matched every simulator capture. The sample size and scheduler variability preclude ranking GPU speed from these runs. The GPU marker supports same-frame placement. Live UI still exceeds 5 px. API 29 runtime, physical Metal, and broader device coverage remain open for these controls.

**Anchor control.** The [independent base control](../benchmarks/mir/graphics/base-anchors.csv) sampled four additional captures per motion and backend. Across 48 frames, maximum tip displacement from the center of the cyan disc bounds was 0.5 px for pan and zoom and 1.12 px for rotation and combined motion. The largest component offsets were 0.5 px horizontally and 1 px vertically. With unscaled RGB captures, use the outer bounding box center of the cyan pixels from the motion detector. In the 16 × 24 px window starting 8 px left and 21 px above that center (integer part), take the bottom midpoint of the last row with all channels above 220. This tests static GPU pin artwork on the moving camera. Animated stacks and cross-renderer cards require separate evidence.

**Marker Lab.** The [sample](../mir/GRAPHICS.md#marker-lab) ran on Honor and the simulator. On Honor, hide and show produced 49 pin recompositions and 98 scale or alpha changes under the deterministic driver, then 50 and 100 under Compose. The screen counter stayed at one and thumbnail fills at three. A single repaint increased fills to four. Raster took 714 µs and request to draw took 16,093 µs for that sample. These are local observations. GPU traffic and time to display remain unknown. Tapping the stack expanded three images. Circle clipping, promotion from symbol to detail to card and the nested Save action worked in the sampled states. On Honor, one Tab followed by three Enter presses cycled through detail, card and symbol with the same visible anchor. These settled captures cannot establish continuity on every intermediate frame or screen reader focus. The host replay matched 14 scale and opacity samples with four C++ commands versus 14 Kotlin property pairs. It exercises no UI.

**Density.** The [host replay](../mir/verification/dense/results.csv) used arm64 OpenJDK 21 with a fresh 1 MiB cache for each 32-frame replay. Six independent JVMs alternated forward and reverse order. Each warmed every workload three times before measuring each once. The table shows the range of [six per-run medians](../mir/verification/dense/medians.csv). The frame log is the first run. It scans, culls, animates, resolves 8 × 8 RGBA payloads and measures integer rounding against the analytical anchor (maximum 0.5 px). Heap samples include the whole JVM. Cache bytes exclude keys, containers and transient allocations. No GPU work, presentation or inter-layer drift enters these CPU frame times.

| Objects | Visible / animated | Shared / unique fills | Shared / unique peak bytes | Shared / unique median ms |
| ---: | ---: | ---: | ---: | ---: |
| 1,000 | 200 / 50 | 8 / 275 | 2,048 / 70,400 | 0.0038–0.0042 / 0.0046–0.0054 |
| 10,000 | 2,000 / 500 | 8 / 2,750 | 2,048 / 704,000 | 0.040–0.042 / 0.053–0.059 |
| 100,000 | 20,000 / 5,000 | 8 / 640,000 | 2,048 / 1,048,576 | 0.372–0.410 / 2.527–2.674 |

The largest unique scan replaced each entry before its next use. Its 5,120,000-byte visible working set exceeded the 1 MiB resident cache. The CPU replay discards each resolved reference immediately. A GPU frame would need retention or placeholders until completion. Treat these counts as inputs for the next resident-set and upload tests. They establish no device capacity.

**Packaging.** All six shader payloads matched in every Android ABI and both iOS executables. The unsigned arm64 iPhone build linked without installation. Five host tests verified the Metal source transformation. The generated source matched byte for byte on both targets after the final build checks were added. Debug APK libmir.so entries were uncompressed. The simulator executable measured 102,020,592 bytes. The linker warned that the ICU data object targets simulator 18.5 above the 16.0 floor. The opt-in Bmaps SharedMirLinkSmoke release framework linked at M22 with a default bundle ID warning. The repeat after the M27 Metal adaptation also linked successfully and passed the Mir and bgfx symbol checks.

| ABI | libmir.so bytes | All native library bytes |
| --- | ---: | ---: |
| arm64-v8a | 4,774,112 | 4,784,208 |
| armeabi-v7a | 3,560,212 | 3,567,464 |
| x86 | 5,397,524 | 5,406,808 |
| x86_64 | 4,955,136 | 4,965,896 |

From the repository root with the mobile tools on PATH and JAVA_HOME set to JDK 21, run the [clear-only scenarios](../mir/GRAPHICS.md#clear-only-lifecycle-probe) after these checks.

```sh
TMPDIR=/tmp python3 -B mir/verification/test_bgfx_dependencies.py --archives "$PWD/mir/build/deps" -v
python3 -B mir/verification/prepare_bgfx.py --check
for mode in Debug Release; do
    cmake -S mir -B "$WORK/$mode" -G Ninja -DCMAKE_BUILD_TYPE="$mode" -DMIR_BGFX_PROBE=ON
    cmake --build "$WORK/$mode" --target mir_probe_test mir_metal_probe_test mir_bgfx_coordinator_test mir_bgfx_exclusion_test mir_bgfx_fatal_test --parallel 3
    ctest --test-dir "$WORK/$mode" -R 'mir_((metal_)?probe|bgfx_(coordinator|exclusion|fatal))_test' --output-on-failure
done
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest :android-sample:assembleDebug --offline --console=plain --no-configuration-cache --max-workers=3
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:linkDebugFrameworkIosSimulatorArm64 --offline --console=plain --no-configuration-cache --max-workers=3
sh mir/iosApp/link.sh
sh mir/verification/mobile-graphics.sh
sh mir/verification/android_restart/test.sh
sh mir/verification/metal-restart.sh
sh mir/android-sample/src/hostTest/m27/test.sh
sh mir/verification/metal-motion.sh
python3 -B mir/verification/test_metal_presentation.py -v
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:linkDebugFrameworkIosArm64 --offline --console=plain --no-configuration-cache --max-workers=3
sh mir/iosApp/link.sh iphoneos
MIR_M20_SHADERC=$PWD/mir/build/deps/host/shaderc MIR_M20_BGFX_INCLUDE=$PWD/mir/build/deps/bgfx-src/bgfx/src python3 -B -m unittest discover -s mir/verification -p 'test_bgfx_shader*.py' -v
python3 -B -m unittest discover -s mir/verification -p 'test_shared_bgfx*_link.py'
./gradlew -Pmir.linkSmoke=true -Pmir.mobile=true -Pmir.samples=true :shared:linkMirLinkSmokeReleaseFrameworkIosSimulatorArm64 --offline --console=plain --no-configuration-cache --max-workers=3 --no-daemon
python3 -B mir/verification/check_shared_bgfx_link.py --require-m21 shared/build/bin/iosSimulatorArm64/mirLinkSmokeReleaseFramework/SharedMirLinkSmoke.framework
python3 -B mir/verification/test_collect_packaged_sizes.py -v
apk=mir/android-sample/build/outputs/apk/debug/android-sample-debug.apk
sim=mir/build/iosSimulatorArm64/MirProbe.app/MirProbe
for sample in "$apk" "$sim" mir/build/iosArm64/MirProbe.app/MirProbe; do
    python3 -B mir/verification/check_packaged_shaders.py mir/build/shader-check/native/shaders/variants "$sample"
done
python3 -B mir/verification/collect_packaged_sizes.py "$apk" "$sim"
```

### Mir integration and stability

**OpenFreeMap.** The constructor supports [online MVT and two detail modes](9_MAP_ENGINE.md#online-vector-detail). Five public sample tiles covering Rome at z0, z5, z9, z12 and z14 decoded into paths on the host. The Android arm64 debug app on Honor ROD2-W09 opened the live source with linked credits and displayed streets, water and local names. Switching detail in place preserved the viewport. The iOS simulator exercised the dense tile renderer, child clipping and 16 versus four draws on a synthetic 2048 px viewport.

**Offline vector baseline.** The [area downloader](12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas) saved a z9–14 area on Honor ROD2-W09. The library reported 1.1 MB. An isolated arm64 debug APK with no INTERNET permission opened the saved map after a cold start, zoomed and switched between Economy and High detail. Focused Android host tests covered selection, provider policy, downloads and display levels. The iOS simulator storage tests exercised vector package reopening and .bmaps export and reimport. These checks establish offline functionality.

**Native contour replay.** Five previously saved OpenFreeMap samples completed Mir’s CPU scan conversion on macOS at z0, z5, z9, z12 and z14. The host harness reported 19,267,584 bytes peak RSS including decode and buffers. C++ checks cover winding, joins, child clipping, malformed paths and budget rejection. JNI tests cover paint order and child selection. The iOS simulator compared a horizontal road against Canvas. In two cold debug launches on Honor ROD2-W09, four process PSS samples during the same offline zoom sequence reached 438,295 KiB with Canvas and 424,707 KiB with Mir. These are sample maxima for the entire app, not continuous peak measurements or a release performance claim.

**Stage 7.1 offline gesture sample.** Honor ROD2-W09 ran an isolated, debug-signed arm64 release build with the downloaded z9–14 area. Day → Night → Day retained the same camera. Road names followed road directions. Android host and iOS simulator checks covered collision retention, readable rotation, page reuse and immutability during cache turnover. The iOS simulator also checked both tile budgets and a day/night/day round trip with one underlying source read. These checks do not measure physical iOS pacing. Owner visual acceptance remains open.

Each mode used four injected two-finger gestures centered at (960, 1500), alternating radius 200 → 390 and back twice, about two seconds per gesture with 650 ms rests. High detail ran first. Count distinct SurfaceFlinger presentation timestamps for the map SurfaceView inside each gesture. Compute intervals only within each gesture. The test excludes idle gaps and does not measure input latency. The earlier online debug sample differs in build, cache state and network access.

| Mode | Presentations | Gesture seconds | Mean presentations/s | p95 interval | Longest interval | Intervals over 25 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| High detail | 470 | 8.168 | 57.54 | 16.63 ms | 66.52 ms | 4 |
| Economy | 469 | 8.121 | 57.75 | 16.63 ms | 33.26 ms | 2 |

This short replay supports keeping High detail as the default. The difference in rare stalls needs more samples before drawing a general performance conclusion.

**Stage 7.2 CPU reference.** After the offline edge fix (6c864437), the [same Honor gesture sequence](../benchmarks/mir/vector/edge-fixed-results.json) yielded 469 presentations in 8.131 s (57.68/s) in High detail and 470 in 8.129 s (57.82/s) in Economy. Both had a 16.63 ms p95, 33.26 ms maximum and two intervals over 25 ms. Networking was available. Camera and cache state were uncontrolled. The matched comparison below supersedes this sample for rollout.

#### Map graphics

**M78d.1.** The [styled path API](../mir/GUIDE.md#styled-paths) supports source sampling and style changes. Eight tests passed on JVM, iOS Simulator and Honor ROD2-W09 (D8 and JUnit on ART). Opus High and Neon High reviewed the API in sequence. The first consumer is the Lab preview below.

**M78d.2.** Native [track clipping](../mir/README.md#track-blocks) shares block measurements with reveal and preserves source locations across viewport cuts. Host CTest passed track clipping, track blocks and scene motion. The first two also passed as ARM64 executables on Honor ROD2-W09.

**M78d.3.** A native CPU reference renders antialiased solid paths into RGBA8 buffers. Host tests check translucent joins, round caps, layer order, budget rejection and pixel coverage against independent distance calculations. Production frame submission remains pending.

**M78d.4.** The CPU reference samples gradients at original edge fractions. Native host tests check fixed pixel expectations under clipping, camera translation, rotation and scaling, missing values and alpha interpolation. See M78d.8 for Kotlin integration.

**M78d.5.** Native [track simplification](../mir/README.md#track-blocks) retains source offsets and limits geometric and channel error. A synthetic straight path of 100,001 vertices reduced to fewer than 500 while retaining a one-sample peak. Real route timings remain pending.

**M78d.6.** The [CPU path reference](../mir/README.md#track-blocks) records IDs during blending. Host tests cover surface and revision mismatches, rotated and simplified geometry, transparent retracing, bounded band rendering and extreme projection scales. Opus High and Neon High reviewed the implementation in sequence. Bmaps checks successful submission for interactive strokes. Physical presentation remains unverified.

**M78d.7.** The CPU reference reuses projected edges for solid-color dash phase and reveal. Four ARM64 tests passed on Honor, including pick gaps. The [phase measurement](../benchmarks/mir/README.md#track-phase-on-honor) isolates a synthetic path. See M78d.8 for animated submission in Lab.

**M78d.8 initial texture preview.** The opt-in [Lab preview](9_MAP_ENGINE.md#track-gradient-preview) renders [styled paths](../mir/GUIDE.md#styled-paths) through JNI and Kotlin/Native. Opus High and Neon High reviewed the animation and integration in sequence. Focused checks passed on host CTest (16), Android host (78), JVM with JNI checking (7) and iOS Simulator (7). The Honor tablet ran six sampler and raster tests on ART before the Kotlin output budget check. An isolated ARM64 release updated without test-only installation. The route and cursor aligned visually in GPU and Canvas captures during replay and at rest. [Short presentation traces](../benchmarks/mir/README.md#honor-gradient-replay) include unexplained gaps. The independent vertex and marker controls passed the viewer suites on Android host and iOS Simulator (258 each). Honor showed a clean default, a million-input preview in plain and gradient modes, and the cursor above ordinary stress pins in both panes. Opus High and Neon High reviewed this change in sequence. The editing preset excludes the gradient by design and by test.

**M78d.8 screen strokes.** The current [Lab track](9_MAP_ENGINE.md#track-gradient-preview) uses camera-dependent detail over the full input, a shared gradient atlas and animated dashes. Opus High and Neon High reviewed indexing, projection and Bmaps integration in sequence. The [Honor screen stroke comparison](../benchmarks/mir/README.md#honor-screen-strokes) covers four short fixed-camera windows. The owner reported no visual issues in the phone preview. Sustained performance and gesture latency remain follow-up measurements.

**M78d.8 activity review.** [Recorded paths](22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) support opt-in measurement colors and grade. Tests cover alignment, ambiguous timestamps, gaps, accumulated grade distance, clipping and part identity. After sequential Opus High and Neon High reviews, the engine and viewer suites passed on Android host in both build profiles and on iOS Simulator with Lab enabled. The phone preview does not establish acceptance with saved activities. Visual checks and timings on real recordings remain open.

**M78d.9.** [Density tiles](../mir/COOKBOOK.md#density-tiles) accumulate weights in a bounded CPU buffer before palette lookup. JVM tests cover overlap, empty areas, clipping and limits.

**M78e.1 isolated groups.** An internal scene prototype records group boundaries in paint order and maps them to projected items after clustering. Timeline samples preserve those boundaries. The [CPU test reference](../mir/mir-core/src/commonTest/kotlin/bes/max/mir/CompositionReference.kt) evaluates one supplied straight-alpha sample per item at a pixel. It rounds source alpha to the nearest byte before source-over and scales already premultiplied group components once. The [composition tests](../mir/mir-core/src/commonTest/kotlin/bes/max/mir/LayerCompositionTest.kt) cover inherited and isolated opacity, order, nesting, empty groups, validation and animation. A group whose composite opacity rounds even opaque pixels to zero contributes no items or tap targets. Seven composition cases passed on JVM and iOS Simulator. Opus High and Neon High reviewed the internal semantics in sequence. The original flat entry points remain available.

**M78e.2.** The opt-in [bgfx composition path](../mir/GRAPHICS.md#isolated-overlays) passed the host Noop submission test for nested, empty, clipped and paired groups, rejection and resource reload after resize. Noop does not validate pixels.

**M78e.3.** [Scene composition](../mir/GUIDE.md#layers) supports alpha masks and three blends. Mask rotation, picking and staging passed JVM and simulator tests. Native tests check blend equations and Noop submission. Device pixel comparison is separate.

**M78e.4.** Vector icons rasterize into reusable scene artwork. JVM tests cover tint, physical size, contour holes, rotation and selection.

**M78e.5.** Box-blurred decoration operates on flattened CPU artwork. JVM tests cover margins, mask ordering, hit exclusion and budget fallback.

**M78e.6.** Theme staging checks shared alignment, coverage, upload and slot limits. JVM tests cover reversal and incomplete coverage. Native Noop accepts paired and single submissions.

**M78e.7.** [Standalone examples](../mir/COOKBOOK.md#compose-map-graphics) and the [Lab comparison](9_MAP_ENGINE.md#composition-preview) exercise the public API. Opus High followed by Neon High reviewed target handling, masked blends and the final icon, decoration, theme and preview changes. The Mir JVM, test-support and simulator reports contain 591 passing cases. Lab Android host checks passed for the two preview cases and 269 viewer tests. The iOS simulator passed 318 map-engine and 269 viewer tests. [Honor captures](../benchmarks/mir/README.md#composition-on-honor) cover Screen and alpha coverage. Device validation of Multiply, full-map transitions, forced resource failure and Metal pixels remains open.

**M78e.8.** [Native decorations](../mir/GRAPHICS.md#isolated-overlays) operate on a dynamic post-raster group. Host Noop checks cover paired submission and retirement. Kotlin tests check staging and fallback without mask loss.

**M78f.** The [comparison API](../mir/COOKBOOK.md#compare-aligned-maps) stages aligned maps with a movable divider or a magnifying lens. JVM checks cover picking, dragging and resize fallback. Noop checks include an empty secondary output.

**M78g.** [Relief tiles](../mir/COOKBOOK.md#light-a-height-tile) use CPU normal preparation and bgfx lighting. Tests cover equal slopes across tiles, missing neighbors, opposite light directions and normal reuse. Opus High followed by Neon High reviewed M78d.9, M78f and M78g. Native Debug and Release passed 87 cases each. Mir reports contain 327 JVM, 269 simulator and 11 test-support cases after JNI and Skiko checks.

**M78 Lab.** [Effects controls](9_MAP_ENGINE.md#composition-preview) expose the five Stage 8 samples and four perspective scenes in the map-only preset. The [Honor measurements](../benchmarks/mir/README.md#composition-on-honor) cover synthetic inputs. Opus High and Neon High identified stale handles on fallback and missing detail refinement. Host tests now cover both conditions, including a full 8 MiB upload displaced by a tint. The [Canvas zoom regression](../benchmarks/mir/README.md#composition-on-honor) reproduced on Honor and passed the same short replay after the retained tile ordering fix.

#### Rendering ownership and correctness

[Stage 9.1](plans/NATIVE_MAP_RENDERER.md#stage-91-rendering-ownership-and-correctness) keeps bgfx and the CPU vector default. [Visibility and recovery](9_MAP_ENGINE.md#vector-diagnostics-and-inspection) use the existing queue and budgets. The [module registry](3_MODULES.md#4-core-layer-infrastructure-shared-ui--data) describes the revised boundary. The [follow-up audit](plans/MIR_BOUNDARY_AUDIT.md#stage-91-recheck) identifies remaining dependencies.

**Migration decision.** Keep one live tile scheduler in Bmaps. The [TS6 replay](plans/MIR_TILE_STREAMING.md#delivery-and-exit-tests) passed on the iOS simulator for settled synthetic raster draws at full and half opacity. The stream still needs a way to retain vector metadata for labels and picking. Motion, cancellation, memory pressure, uploads, latency and simultaneous maps need comparative evidence before switching.

**Integration.** The [package check](../scripts/engine_dependencies.py) reports no cycle in the production package graph. Map contracts and camera state are independent of renderer orchestration. [Maven mode](9_MAP_ENGINE.md#bmaps-with-maven-artifacts) uses local artifacts. The default remains the composite. Repository extraction and remote publication are separate owner decisions. [Stage 10](plans/NATIVE_MAP_RENDERER.md#stage-10-prepare-independent-maven-distribution-m79m80) covers release preparation.

**Local regression, 2026-12-22.** Bmaps passed 773 Android host and unit tests in the normal profile, 904 in the overlapping Lab profile, 154 Android 16 emulator tests and 801 iOS simulator tests. Mir passed 352 JVM tests with native Skiko, 294 iOS simulator tests and 103 native tests. DEM checks and the Python suites passed (134 Bmaps, 77 Mir). Three sequential Opus and Neon review rounds covered selected excerpts of the extension. The reviews caught a missing canvas fallback and prompted additional isolation checks.

The [distribution job](../scripts/ci/mir_distribution.sh) passed locally at `24c14259`. It compared the JVM and iOS API dumps and selected Android binding signatures, removed the exported Mir sources, assembled the Bmaps ARM64 debug APK and linked the shared iOS simulator framework. An earlier isolated Bmaps build also packaged all four Android ABIs. A separate consumer ran the [floor plan](../mir/verification/publication-consumer/src/commonMain/kotlin/smoke/FloorPlan.kt) on JVM, checked the native Android payload and linked iOS device and simulator executables. These checks used local Maven artifacts and cached dependencies.

**Device evidence.** The [Honor overlay checks](../benchmarks/mir/README.md#honor-overlay-checks) cover a short Innsbruck City replay. Large saved maps and live online maps still need separate visual acceptance. No physical iOS performance measurements are available.

#### Mir distribution

See the [current candidate and remaining checks](#android-renderer-handoff). The [M79.1 audit](plans/MIR_DISTRIBUTION_AUDIT.md) covers the merged Stage 9.1 sources at `76fd48b9`. The owner reported passing CI for PR #12. The [distribution contract](../mir/DISTRIBUTION.md) defines the preview. The [candidate profile](9_MAP_ENGINE.md#bmaps-with-maven-artifacts) disables substitution. Bmaps still defaults to the composite.

**Local candidate.** On 2026-12-22 the committed export at `82a083ee93cc71ac7e57376e9ce0f9e3e88e4832` produced eleven modules under `io.github.besmax.mir` at `0.1.0-alpha01`. The [local rehearsal](../mir/DISTRIBUTION.md#local-rehearsal) used the disposable fingerprint `14E3DF24A3AE6FAE36D945757E26738E77294326` and manifest SHA-256 `6332a934d14f5635552ce56ec5293f6f31246990a079fa646250013e5da68502`. The destination was a temporary file repository under `deployment/published/maven`. The manifest identifies a test deployment. The owner confirmed the original code rights and control of the GitHub name. No public deployment, account action, license change or release key was involved.

| Audit risk | Result and limit |
| --- | --- |
| JVM linkage | A fresh Gradle user home resolved core without Bmaps, Compose or JNI. Projection worked. Removing the JVM module from a repository copy failed offline despite the populated cache. The [plane example](../mir/examples/preview/plane/src/jvmMain/kotlin/Plane.kt) verified picking and typed refusal with absent and Stage 9.1 JNI. A previously compiled plane client ran against the candidate with current JNI. |
| Mobile presentation | The [external example](../mir/GUIDE.md#run-the-maven-preview) displayed a selectable floor plan and local Mercator grid. On an ARM64 API 36 emulator launched with `-feature -Vulkan`, selection changed the gate color and the grid returned after surface replacement. The iPhone 17 Pro simulator on iOS 26.0 showed both panels after background and foreground in the same process. The Android APK also displayed both panels on Honor ROD2-W09. An earlier build also ran on CPH2645. The emulator still advertised Vulkan features. The screenshots establish visible output without identifying the selected backend. |
| Streaming and ownership | The old compiled probe now accepts equivalent vector declarations and stops waiting when the owner terminates. The managed presenter limits cold uploads to 8 MiB. The manual 16 MiB probe still exceeds the standard cache. Package v1 validation has a separate style profile. Bmaps retains its own graphics host and demand queue. Compare accepted picks, labels, frame identity and recovery before migrating the host. Require differential replay for [TS6](plans/MIR_TILE_STREAMING.md#delivery-and-exit-tests). |
| ABI | Kotlin baselines, selected Android descriptors and Dokka passed. Clang parsed 22 C headers for four Android ABIs and both Apple ARM64 targets. Compared record layouts matched Stage 9.1. Widening a field in a copy was detected, as was an altered JVM descriptor. The only added C or JNI export on each Android ABI and the host was the JNI protocol probe. That ARM64 library exported 5,884 definitions. See the [Android compatibility rehearsal](#android-compatibility-rehearsal) for the export comparison. |
| Redistribution | The R8 APK preserved all four native libraries and 17 notice and lock assets byte for byte. The simulator installer copied 17 matching resources from the interop KLIB. Each Apple interop KLIB contains 97 object files in five archives covering Mir, bgfx, bx, bimg with ASTC and shaders. Complete the linked component and runtime license inventory before distribution. |
| Packaging | The local stages verified 390 repository files including 65 signed payloads. Wrong revision, wrong manifest digest, modified AAR and missing KLIB were rejected. The R8 APK passed 16 KiB ZIP and ELF alignment for all four ABIs. Runtime pages were 4 KiB. Both Apple debug executables and the device release executable (`linkReleaseExecutableIosArm64`) linked with iOS 16 deployment targets and system load paths. |
| Performance | Across five pairs of JVM processes the [plane workload](plans/MIR_DISTRIBUTION_AUDIT.md#a-plane-outside-cartography) retained every offscreen marker. At 10,000 objects the medians of frame construction p50/p95 were 0.809/0.937 ms on Stage 9.1 and 0.822/0.934 ms on this candidate. This comparison excludes display timing. The half-pixel round-trip loss at a center of 10¹² persisted. |

**Review decisions.** Claude Opus High followed by Gemini Neon High reviewed design, API, lifecycle, packaging and rehearsal independently. Findings led to synchronous stop before draining readers, single failure delivery on overlapping cancellation and detach, build-specific graphics failure records, variant checks and revision-bound activation. A regression test lost the stop error before the final correction. It now covers two devices and prevents a new start until the previous device releases ownership. The suspected missing test-support dependency did not reproduce. Real Gradle metadata disproved a proposed equality check between logical names and URLs. The verifier checks each against its own expected value.

Both final reviews found no blocking defect in the supported local rehearsal. They identified two limits of the committed tests. In a separate JVM experiment with JNI, a live tile reader suspended until cancellation. Ten repetitions with a simulated failed device stop reported one driver failure before the reader began cleanup. The owner waited for the reader even when the window was invalidated during cleanup. In a second experiment, replacing each differing logical name with its URL individually in a copy of the real metadata produced 16 rejections. Neither probe covers fatal hardware failures. The managed host still discards the result of stream closure. Wrong-thread and outstanding-borrow errors are diagnostic risks if confinement changes.

**Local regression.** The producer used macOS ARM64 and the [pinned toolchain](../mir/DISTRIBUTION.md#release-boundary). Mobile dependencies were cached. AGP 9.1.0 reported testing up to compile SDK 36.1 while this build used 37. Kotlin/Native emitted cache member warnings during debug linking. The consumer used an exported example with its own catalog. All 130 local links from the guide, cookbook and distribution contract resolved inside the export. Seven contributor links in the README and graphics history still require the parent checkout. The verbatim third-party overview also uses a repository-relative link. The native packages include the actual texts. The [producer commands](../mir/DISTRIBUTION.md#local-rehearsal) and [consumer commands](../mir/GUIDE.md#run-the-maven-preview) used a fresh directory for this revision.

| Check | Local result |
| --- | --- |
| Native | `ctest --test-dir "$build" --output-on-failure` passed 80/80 in Release with host JNI and 80/80 in Debug with AddressSanitizer and UndefinedBehaviorSanitizer. The DEM tests passed in both configurations including 512 MiB random access. |
| Mir source suites | 676 tests passed with no XML skips. Core JVM and simulator contributed 258 and 262, Compose 35 and 29, sample 69 and 12, test support 11. The sample JVM used the local Skiko library path. KDoc covered 909 declarations in 108 files. |
| Python | 142 script checks and 93 Mir verification checks passed. The latter used both discovery patterns, the pinned archives for `test_bgfx_dependencies` and the real shader compiler. |
| Bmaps candidate | 771 Android host, 3 debug unit, 154 emulator and 802 iOS simulator tests passed. The debug APK and shared simulator framework built. Repeating the host tests with both Maven properties removed passed the same 774 test cases by class and name. No remote CI run was requested. |

The Bmaps runs used the following tasks with JDK 21, the local repository and the simulator UDID. For instrumentation, install the debug app and four test APKs on the selected emulator and run each Bmaps runner with `adb shell am instrument -w`.

```sh
./gradlew --offline --no-build-cache --no-configuration-cache --max-workers=1 \
    -Pkotlin.compiler.execution.strategy=in-process -Pandroid.builder.sdkDownload=false \
    -Pbmaps.mirRepository="$repo" -Pbmaps.mirCandidate=true -Pbmaps.cmake="$(command -v cmake)" \
    -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false \
    testAndroidHostTest --rerun testDebugUnitTest --rerun :androidApp:assembleDebug \
    :androidApp:assembleDebugAndroidTest :core:storage:assembleAndroidDeviceTest \
    :domain:activity:assembleAndroidDeviceTest :domain:map-builder:assembleAndroidDeviceTest --continue
./gradlew --offline --no-build-cache --no-configuration-cache --max-workers=1 \
    -Pkotlin.compiler.execution.strategy=in-process -Pandroid.builder.sdkDownload=false \
    -Pbmaps.mirRepository="$repo" -Pbmaps.mirCandidate=true -Pbmaps.cmake="$(command -v cmake)" \
    -Pbmaps.test.iosDevice="$udid" iosSimulatorArm64Test --rerun :shared:linkDebugFrameworkIosSimulatorArm64 --continue
```

**Notice verification.** On 2026-12-23 the local rehearsal at `ca8ae8b0` included the [documentation notice fix](18_LICENSING_AND_PROVENANCE.md#documentation-assets). All 208 producer tasks completed. The stricter verifier rechecked the local deployment with disposable fingerprint `CDF74F1B15224DE1A351FF5E1011ED0BABB3D92B` and manifest SHA-256 `de822b93d5d255499d5b3a6915ecd925b1c8cbec7297969a8801b0e9491b18f8`. All eleven reference archives passed. Adding `scripts/unreviewed.html` to a copy of the core JAR failed verification. The mobile and consumer results above remain specific to the earlier rehearsal.

**Local release checks on 2026-12-23.** The [rehearsal](../mir/DISTRIBUTION.md#local-rehearsal) exported `67ca6715ead756d04e7642587c2e0c84716c3e8c`. All 209 producer tasks completed. Local validation and promotion preserved manifest SHA-256 `9ce604265a1557aed9bb5d075232fc848a55b460cb5bdd783c20ea7efb22559a` with disposable fingerprint `EF1D3892C7C62C12905BF341E4650ED1DAF5F0DF`. The eleven modules in group `io.github.besmax.mir` at `0.1.0-alpha01` remained in a temporary file repository. No production key or public service was involved.

| Check | Evidence and limits |
| --- | --- |
| Native rights | The [component review](18_LICENSING_AND_PROVENANCE.md#native-distribution-terms) identified missing file-level credits in this rehearsal. Exclude its digest from release approval. The signed Android native AAR SHA-256 was `6ceb47abc7d7fec71446800ff36983d00925bfb39077547601f0d345f97fe4c0`. Link map replays and stripped outputs matched all four AAR libraries. All four NDK build notes identified r28c 13676358. The source JAR contained the nine rebuilt shaders and no native tests. All eleven Javadoc JARs contained the reviewed Dokka notice. The external R8 APK retained all four libraries and 18 notice and metadata files unchanged. The simulator app retained 17 matching KLIB resources. |
| Core checks | Release with host JNI and Debug with AddressSanitizer and UndefinedBehaviorSanitizer each passed 80/80 CTest cases. Mir passed 676 JVM and simulator cases including JNI and Skiko. Bmaps passed 142 Python checks and Mir passed 105. The initial discovery lacked the Gradle wrapper path and archive argument. Repeating `test_build_profiles` and `publication_test` with `GRADLE` set and running `test_bgfx_dependencies.py --archives mir/build/deps` passed. |
| Android preview | The exported [preview](../mir/GUIDE.md#run-the-maven-preview) passed `verifyPlane` and R8. APK SHA-256 `d5f7974df1279c8fc71d9c7919d1d512760c3879e3b5a94e4cb3607442f456de` passed `zipalign -c -P 16 4`. All ELF loads had 16 KiB alignment. Android 35 ARM64 Google APIs 16 KiB r5 returned 16384 from `getconf PAGE_SIZE`. The selected gate and grid survived surface replacement and backgrounding. In a separate debug install, injecting the current build’s Vulkan failure marker forced GLES to display the grid. A second GLES marker stopped the grid while the floor plan stayed visible. Reinstalling the release restored both. This tests recorded failures without crashing a driver. |
| Minimum Android | Google APIs ARM64 API 29 r13 returned 4096. SwiftShader showed the grid below a black Compose region in both release and debug. The emulator logged bgfx Vulkan device creation. Disabling Vulkan still produced the black region and emulator color buffer errors. Host GPU mode stopped responding. A temporary client replacing the tile surface with a plain Android SurfaceView painted via Canvas reproduced the black region. Removing the surface restored the floor plan and picking. See the [Android 10 retest](#android-compatibility-rehearsal). |
| Apple preview | Both ARM64 debug executables and the device release executable linked with system dependencies and minimum iOS 16.0 per `vtool -show-build`. On iPhone 17 Pro simulator iOS 26.0 both scenes displayed before and after foregrounding. [Xcode 27.2](https://developer.apple.com/xcode/system-requirements) supports simulator runtimes from iOS 17. A minimum OS run needs another toolchain. |
| Bmaps Android | The commands above passed 774 host and 154 instrumentation cases on the Maven profile, including map recreation on the 16 KiB emulator. Both ARM64 release builds started. R8 warned about xmlutil service entries in both. The candidate APK retained the exact AAR library alongside Bmaps’ shared C++ runtime. The composite library differed, including build paths and compiler timestamps. The two build profiles do not establish binary reproducibility. |
| Visual comparison | The release start screens matched outside the status bar. Only debug allows the offline fixture. On the 720 × 1280 emulator both builds opened the same map. A 460 ms swipe from (487,562) to (254,717) ended at different positions. Repeating with explicit moves via (418,607), a 600 ms hold at the endpoint and a final stationary move before release gave identical content outside the status bar after drag, two taps and backgrounding. The taps did not establish a zoom change. For this single controlled pass `dumpsys gfxinfo` reported 19/201 janky frames for Maven and 22/198 for composite. These are whole-window counts under emulation. They cannot establish GPU performance or fling parity. |
| Native coexistence | NDK `llvm-nm -D --defined-only --extern-only -j` found 5,884 distinct names on ARM64, 5,895 on ARMv7, 5,885 on x86 and 5,851 on x86_64. The ARM64 APK’s `libc++_shared.so` and `libmir.so` defined 2,012 names in common. Mir also exported 29 `__cxa_` names and 1,614 names containing `4bgfx`. Overlap establishes exposure. No interposition crash was observed. Review the [NDK runtime policy](https://developer.android.com/ndk/guides/cpp-support) and [symbol visibility](https://developer.android.com/ndk/guides/symbol-visibility), restrict exports to supported C and JNI entry points, then retest both library load orders. |
| Bmaps Apple | All 802 iOS simulator tests passed on the Maven profile and the shared debug framework linked. The Xcode debug host launched on the same simulator under a temporary bundle ID. Its twelve graphics notice files matched the signed interop KLIB. |

The same macOS ARM64 toolchain and Bmaps commands above used the new promoted repository and Xcode 27.2. JUnit XML showed zero skipped Mir and Bmaps cases. Android runner totals were 3, 11, 62 and 78 with no reported failures. The Mir rerun used `./gradlew -p mir --offline -Pmir.samples=true` with `jvmTest` and `iosSimulatorArm64Test` for core, Compose and sample plus `:mir-test-support:test`. A temporary init script set the sample’s `skiko.library.path` to the extracted Skiko 0.150.1 ARM64 runtime and selected the booted simulator. The count includes the replacement `:mir-core:jvmTest --rerun -Pmir.jniHostDir=<Release build>` with JNI enabled, excluding the overlapping 189-case run.

Both review rounds ran Claude Opus High followed by Gemini Neon High. Review caught incomplete runtime text boundaries and prompted exact archive comparisons. Rechecking the signed files ruled out missing Dokka notices. The ARM64-only Bionic assembly include is conditional in the upstream source. Object-level review found a separate MIT block in bx and an additional Metal copyright. The two reviews also prompted the export comparison and the independent SurfaceView control.

**Replacement notice build.** The clean local export of `f2e19b6552d70917350ce1571b346598387e955f` replaced the earlier notice builds. The disposable fingerprint was `4D764B315DBC64EA77A7060935BD30FE9C6D8DE2`. Upload, validation and local promotion manifests matched SHA-256 `daaa43128e0e7887d4ee55effd2c59ce58374ea531a73da83ab0bfd7a1c6adac`. The eleven modules remained in `deployment/published/maven` under the temporary rehearsal directory. The Android native AAR SHA-256 was `f1c3d5e908c12d8815b53d8bae68590d090c9431896a6f83756d44477dc773ea`.

* All 209 producer tasks completed. All six CMake caches disabled probes. Repeated link maps, stripped libraries, Apple archive inspection, source and Dokka checks matched the [updated inventory](18_LICENSING_AND_PROVENANCE.md#native-distribution-terms). Symbol overlap was unchanged.
* The R8 preview APK (`342fae443b22bed492d2ca865befb94d91d08173350be57c8c31907b826a7d68`) passed ZIP and ELF alignment, retained all 18 native assets and displayed both scenes on Honor ROD2-W09 (API 36, 4 KiB). Tapping the gate changed its center from orange to blue. Bmaps ARM64 debug and R8 release APKs retained all twelve updated graphics files and the runtime notice. The release SHA-256 values were `0136013f3dc4d9e600d4f94a33b1d35aba50130b399e761fd9fef9d0e578a4f9` (composite) and `37b2258c1a773d5722764e10de32e09c4d9989bd31e78f43e179c8a7bdbf1fdc` (Maven). The Maven variant had two copies of each, from the shell and the AAR. The composite had one.
* The external plane check passed. All three Apple executable links passed again. The simulator app retained the 17 updated resources and displayed both scenes after foregrounding. Python checks passed for Mir (107) and Bmaps (143, after the standalone checker correction at `17665baa`). The earlier full mobile regression, API 29, 16 KiB runtime and Bmaps visual comparisons remain evidence for `67ca6715` only. Repeat them on the eventual release digest.

The final independent Opus High and Neon High reviews requested checks of generated Metal sources, notice delivery after R8 and evidence for the replacement digest. Those checks passed. Before switching Bmaps to Maven, address duplicate notice delivery and the Android-only notice in shared resources. Both Bmaps release profiles still emitted xmlutil service warnings.

##### Android compatibility rehearsal

The Android 10 compatibility candidate came from `f0ceba81406a6cf6d5886f75b2041417c3959ca9`. The [rehearsal](../mir/DISTRIBUTION.md#local-rehearsal) completed 208 producer tasks for eleven modules in group `io.github.besmax.mir` at version `0.1.0-alpha01`. The disposable fingerprint was `96EB63EA646ABF37EA59C1382303A28E770BA2B0`. All three local manifests matched SHA-256 `8a658e50915325ed7e4546c66a55419b09bcc20546214e6339674825dcfef744`. This replaced the earlier local candidates. The rows below report local runs on that revision with populated mobile dependency caches. Tests of modified preview clients used the same promoted Maven directory.

| Check | Evidence and limits |
| --- | --- |
| Android packaging | The signed native AAR (`d994f358d89436df2e0a785c9cbf2cda228d8454e88d305e8db23eb0e20b3b75`) passed [link replay](18_LICENSING_AND_PROVENANCE.md#native-archive-and-link-evidence). The external R8 APK (`6097b4a0e167dd8aed0aeea43215cec230f9444cf24e2367304c04889ed18ed0`) retained all four libraries and 18 assets byte for byte. All ELF loads met 16 KiB alignment and `zipalign -c -P 16 4` passed. The nine source shaders, two interop archive inventories and eleven Dokka notice checks passed. |
| Native coexistence | The [export gate](../mir/DISTRIBUTION.md#android-symbol-boundary) rejected the previous AAR. Each ABI now exports 54 C and 37 JNI names. ARM64 overlap with Bmaps’ shared libc++ fell from 2,012 names to zero. A temporary R8 client loaded Mir before and after a second shared object with the same pinned bgfx archives and Bmaps’ shared libc++. Each cold start on API 29 kept the second Noop renderer active while Mir submitted the grid. The peer submitted again and shut down. Both panels remained visible. This covers independent state and loading order on ARM64. It does not exercise two simultaneous GPU backends. |
| Android 10 | On the same API 29 r13 ARM64 SwiftShader emulator, the [preview check](../mir/GUIDE.md#run-the-maven-preview) went from zero orange gate pixels to 3,422, with 334,560 grid pixels. Picking, caption restart and three hot returns from Home preserved the blue selection and grid. The preview logged fresh submissions for attempt 1 after each return. A temporary preview set `android.R.id.content` to `INVISIBLE` four seconds after launch and restored `VISIBLE` 2.5 seconds later. The previous window-only build logged no new frame after showing it. The final build logged two. This tests resubmission without directly observing lease release. Physical Android 10 and frame pacing with TextureView remain unmeasured. |
| Android 15 | The same external R8 client passed on the API 35 r5 ARM64 Google APIs image with `getconf PAGE_SIZE` reporting 16384. Selection, restart and three hot returns preserved 2,970 selected gate pixels and 318,240 grid pixels. All four Bmaps Maven instrumentation suites passed (3, 11, 62 and 78 tests). |
| Android 15 ancestor visibility | A separate client hid the content parent for 5.5 seconds. The SurfaceFlinger layer IDs persisted. The fresh-submission assertion failed on show. A repeat confirmed both panels disappeared, returned with the original pixel counts and accepted a pick. Explicit restart produced new submissions. Unlike Home, hiding an ancestor alone did not establish release of the single graphics lease. The [two-host check](#android-renderer-handoff) below reproduces the ownership failure. |
| Apple | The external preview linked ARM64 debug executables for the simulator and device and an ARM64 release executable for the device. `vtool` reported minimum iOS 16.0 and `otool` found only system dependencies. The iPhone 17 Pro simulator on iOS 26.0 displayed the floor plan and grid before and after foregrounding. Its 17 notice and metadata files matched the signed interop KLIB. All 802 Maven Bmaps simulator tests passed and the shared framework linked. |
| Recovery | Debug marker injection on API 29 and 35 exercised Vulkan denial, GLES fallback, terminal GLES denial and reset on reinstall. The installed preview APK hashes on API 35 and Honor matched the R8 hash above. The Honor ROD2-W09 (API 36, 4 KiB) displayed the R8 grid. The gate changed from `eb5734` to `295ef6` after selection. |
| Regression | Both CTest configurations passed 80/80. Python passed 143 Bmaps and 109 Mir checks. Both suites were repeated after the final Android changes. Mir passed 676 JVM and simulator cases including JNI. The exported plane example passed. Both Android profiles passed 774 host tests each. Bmaps ARM64 release SHA-256 was `0ae0c8c5022b602727551332e6c0c4e95a871640a69247095304c4d727b66b64` for composite and `f671306ce580f2c7184adc8ce6443514669bc86253425003f958a9bc32a2a41d` for Maven. The Maven APK contained the exact AAR library. Both retained graphics and runtime notices with the previously observed duplication in Maven. |
| Bmaps visual comparison | On API 35 the two release start screens matched pixel for pixel. Repeating the controlled fixture drag described above gave identical content outside the status bar before and after the drag, taps and return from Home. The 460 ms swipe differed by 248,940 pixels between profiles in rows 60–1179. Repeating on the same Maven APK differed by 223,080 pixels. The initial maps matched. Shell swipe timing cannot isolate a packaging regression. See the [controlled replay](#android-gesture-comparison) for the later fixture check. |

Sequential Opus High and Neon High reviews prompted checks for stray libraries, optional probes, hidden windows and ancestor visibility. The debug probe and Direct libraries linked separately. The source and old exports contained no JNI load or unload callback. JNI owns a native window reference and the presenter confines submissions and teardown to the UI thread.

For the additional hot-return check, start with the [installed preview check](../mir/GUIDE.md#run-the-maven-preview). Use `adb shell pidof org.example.mirpreview` and `adb logcat -d --pid="$pid" -s System.out:I`. Record the last `Mir submitted` line two seconds after Home. Bring the task back using `adb shell am start -W -n org.example.mirpreview/.PreviewActivity`. Require the same PID, a newer submission with `attempt=1` and both selected gate and grid pixels. Repeat three times. The committed screenshot check alone cannot distinguish stale frames. The peer and visibility clients were temporary experiments. Their logs are outside the signed manifest. The installed APK on the temporary API 29 emulator was not independently hashed before deletion.

##### Android renderer handoff

The [local rehearsal](../mir/DISTRIBUTION.md#local-rehearsal) exported `447bcdd4d54dfccb47fb6e64cd13e32dbf7ccf35`. All 208 producer tasks passed for the same eleven preview modules. The disposable fingerprint was `51E599B2575C311BA5BED80FBB99BAFBAD894A92`. Upload, validation and local promotion manifests matched SHA-256 `e2e3320544bb71c89506f2b7653fcd58aad4b6899c44cd26baca5ab6b880ed55`. The table above remains evidence for the earlier digest.

On the temporary 720×1280 ARM64 API 36 emulator, the [debug handoff activity](../mir/examples/preview/android/src/debug/kotlin/HandoffActivity.kt) kept two Compose hosts attached in one activity. Both Opus High and Neon High identified a stale-buffer blind spot when the hosts looked identical. The revised client intercepts Space before Compose and gives the second grid a magenta half. Against `f0ceba81`, the second host reported `Busy`. With the same revised client against `447bcdd4`, the [handoff check](../mir/GUIDE.md#run-the-maven-preview) passed 0 → 1 → 0 → 1 → 0. An additional screenshot and log check counted 166,296 magenta pixels on each second-host frame and zero on each first-host frame, with no hidden-host submissions after each switch. This did not reproduce stale-layer occlusion. The JVM plane and R8 single-host selection, restart and foreground checks passed. The client refinements postdate the producer export. These runs do not establish device-wide behavior on every Android release.

##### Android gesture comparison

The [timestamped replay](23_CI_CD.md#android-gesture-replay) compared the composite and the local Maven build above on the same API 36 emulator. The Maven debug APK contained the exact ARM64 library from the promoted AAR. A stationary tap used as a negative control timed out waiting for a changed image. All eight isolated runs with `--reset-app` passed. SHA-256 prefixes for the central crop were `b13fb4c52a04f135` initially, `0c66a514b0011f82` after a fling and `2b3e39e572a5b9a3` after holding. Each case matched across repeats and profiles. This establishes endpoint parity for one default-inertia fixture. It leaves production maps, other velocities and physical timing open.

Opus High followed by Neon High reviewed the replay. The final runs launched with the fixture extra from the start, advanced event time without a synthetic stationary move and spaced the pixel samples. Adaptive inertia requires inspection mode and was off. The complete app instrumentation runner passed 5/5 on each profile. The Mir source suites above passed 676 cases with no XML skips. The Python script suite passed 144 cases.

**Physical Android comparison.** The [Honor release comparison](../benchmarks/mir/README.md#maven-and-composite-on-honor) covers two distinct workloads. Mir Lab provided matched vector scenes, labels, POIs and timed flights. The regular viewer exercised raster import, repeated navigation and gestures with the same local candidate. Both builds rejected the dense Innsbruck tiles under the standalone MBTiles rules. The flight timings apply only to Lab.

**Acceptance pending.** Keep [M80](plans/NATIVE_MAP_RENDERER.md#m80-deliver-and-verify-the-approved-version) blocked. Reconcile the [candidate matrix](plans/NATIVE_MAP_RENDERER.md#candidate-and-release-verification) with the exact release inputs and complete the outstanding regression and paired review before owner acceptance. The local runs used cached mobile dependencies. iOS 16 execution remains unverified. Recovery evidence uses injected failures. Physical Apple measurements remain unavailable. Check [downstream packaging](18_LICENSING_AND_PROVENANCE.md#native-distribution-terms) and [Central eligibility](18_LICENSING_AND_PROVENANCE.md#maven-central-decision) before release. Public namespace and production signing remain open. Local acceptance would confer no permission to publish.

#### Perspective camera

**Field checks 9.1.** The offline field tools decode Terrarium pixels and resample a shared elevation grid. [Terrain draping](../mir/COOKBOOK.md#perspective-surfaces) accepts optional vertex lighting. Focused Python and Mir JVM tests cover height decoding, seams, missing samples and depth parity.

**Field checks 9.2.** Offline preparation joins matching height bands, omits hidden parts and triangulates roofs around courtyards. Mir accepts opaque depth-tested triangles within the existing shared vertex limit. Python and JVM tests cover courtyard area, perimeter edges, overlap and rejection on overflow.

**Field checks 9.3.** Mir Lab can open the optional [Innsbruck scene](9_MAP_ENGINE.md#innsbruck-field-scene). Buildings and terrain share one metric frame. Android host checks cover the mesh diagonal, lighting, source changes and malformed packets.

**Field checks 9.4.** A prepared GPX segment drives the terrain ribbon and flight camera. The bundled world demo retains its synthetic flight.

**Field checks 9.5.** At `003b0f19`, the Lab profile passed 615 Android host and 625 iOS simulator tests across the map engine and viewer. The normal profile passed 496 Android host tests in those modules. [Honor measurements](../benchmarks/mir/README.md#innsbruck-on-honor) cover two short replays, interruption and flat parity. Opus High reviewed the design and cumulative implementation. Neon High reviewed the cumulative changes at `21f73476` and found no blockers for the trusted local fixture. Follow-ups include reducing per-frame building allocations and deferring scene loading until selection. User acceptance remains open.

**Field checks 9.6.** At `2ceb589b`, the map engine and viewer passed 652 Lab Android host tests, 665 Lab iOS simulator tests and 521 normal Android host tests. Mir Lab uses [map data and projected overlays](9_MAP_ENGINE.md#terrain-and-screen-overlays) for compatible sources. The local vector examples and saved maps share the tile detail pipeline. Live vector diagnostics can extrude buildings over a plane. Opus High and Neon High reviewed the design, rendering, inspection cache and picking. On Honor, checks covered Innsbruck, San Francisco without a route and a reduced standalone MBTiles sample without a DEM. Full-density standalone import, live online verification, large saved DEMs and user acceptance remain open. See [measurements and limitations](../benchmarks/mir/README.md#innsbruck-on-honor).

**POI placement.** Mir owns spatial ordering, collision with placed labels and icons, alpha picking and texture grouping. Bmaps maps feature attributes and owns [filter controls](9_MAP_ENGINE.md#vector-diagnostics-and-inspection). Mir now handles [label selection and history](../mir/COOKBOOK.md#place-point-and-road-labels). Opus High and Neon High reviewed placement and grouping. At `7f8544bd`, 10 Mir JVM POI tests, 657 Lab Android host tests and 670 Lab iOS simulator tests passed. The normal Android host run recorded three viewer failures involving an unset Main dispatcher in TrackViewModelTest and uncaught exceptions before subsequent tests. Two reruns passed all 526 tests without edits. See [Honor replay results](../benchmarks/mir/README.md#vector-source-and-screen-overlays).

**Map adapter and POI visibility.** At `78a21606`, the [adapter packages](3_MODULES.md#4-core-layer-infrastructure-shared-ui--data) use a shared map API for both tile kinds. Focused checks passed for the engine and viewer in Lab (659 Android host and 672 iOS simulator tests) and the ordinary profile (528 Android host tests). The constructor, provider and map-builder modules passed 113 Android host tests. Android instrumentation sources compiled. On Honor ROD2-W09 at 42° in Innsbruck, the [zoom cutoff](9_MAP_ENGINE.md#vector-diagnostics-and-inspection) hid icons on the overview with Other enabled and restored them at street scale. A capture during zoom showed missing buildings and icons together. Both returned at detail. The cause and dense-map coverage at street scale remain unverified.

**M78h.1.** The internal [native projection](../mir/native/src/camera/perspective.hpp) uses center-relative physical pixels and the existing split-coordinate camera. It supports a 45 degree vertical field of view and experimental pitch from 0 to 55 degrees. Ground hits and projection share a depth interval from 1/16 to 4 times the camera-to-target distance. The focused host suite passed flat parity, tilted landmarks, horizon rejection, round trips and extreme tile origins. The default camera remains flat.

**M78h.2.** A native gesture batch produces one tentative camera revision. The internal frame pairs a projection with the existing surface generation and submission revision. Seven focused host tests passed, including a combined pan, scale, rotation and tilt near extreme tile origins, atomic rejection and stale picks. Lab uses successful submission as its interaction boundary.

**M78h.3 prototype.** The [plane tile planner](../mir/native/src/raster/perspective_tiles.hpp) filters candidates within one source level using the existing limits. The integer envelope takes over for spans of at least 2²⁴ tiles. The native camera estimates the largest local scale for refinement. A retained patch stores ground bounds and UVs independently of its GPU slot. Tests check all pixel centers for 24 combinations of pitch and rotation, wrapped placement, work and tile limits, local scale and repositioning after zoom. Bmaps uses the expanded envelope described below. Per-tile level selection from the native footprint is still experimental.

**M78h.4 prototype.** The internal [bgfx plane submission](../mir/native/src/graphics/bgfx/bgfx_plane.hpp) applies pitch through a homogeneous projection matrix. Flat views reuse the original transform. Opus High and Neon High reviewed projection and gestures, then coverage and rendering. Eighteen focused tests passed in both Debug and Release. The matrix tests compare the two backend depth conventions against CPU projection. Noop validates submissions, viewport and revision rejection. Checkerboard seams and marker alignment still need visual verification.

**M78h.5.** In Mir Lab choose the raster-only preset and **Two-finger tilt** to start flat. Swipe up or down with two fingers to adjust the pitch. Three fingers hide or restore the controls. The switch defaults to off. Explicit perspective, terrain, building and flight previews also expose a 0 to 55 degree slider. The [ordinary viewer](13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-immersive-mode) has an independent setting. The primary pane expands the tile envelope for the top corners and maps gestures through the submitted projection. The reference stays flat. The existing streaming budget chooses one base level. A single raster layer can refine by up to two levels according to [projected detail](9_MAP_ENGINE.md#tile-loading-and-transitions). Host checks covered projection, coverage, submission and retirement. The online constructor stays flat in shipped builds. The [Honor probe](../benchmarks/mir/README.md#honor-perspective-checks) enabled tilt temporarily for live raster and vector checks.

**Tilt verification.** The [Honor checks](../benchmarks/mir/README.md#honor-perspective-checks) cover the ordinary offline viewer and Mir Lab. Focused checks passed for Android host (493 ordinary, 610 Lab), iOS simulator (613 Lab), Mir JVM (33) and six bgfx tests in each of Debug and Release. The Android totals share common tests. Opus High and Neon High reviewed gesture arbitration and projection. Physical touch ergonomics and product acceptance remain open.

**Adaptive tilt detail.** The [Honor comparison](../benchmarks/mir/README.md#honor-perspective-checks) measured local contrast, flat-frame identity and memory during zoom cycles. Opus High and Neon High reviewed coverage and refinement. Focused map-engine and viewer tests passed on Android host (490 ordinary, 607 Lab) and iOS simulator (617 Lab). Online traffic and sustained motion still need evaluation.

**M78i.** On the bundled world map, Mir Lab 3D terrain drapes raster imagery over an anchored synthetic height field. Mir accepts caller-supplied [height samples](../mir/COOKBOOK.md#perspective-surfaces). The same triangles drive terrain picking and depth-tested rendering. JVM checks cover missing samples, mixed-resolution edges and peak picking. Native Noop checks exercise packet validation.

**M78j.** The synthetic Buildings preset adds 20 extrusions. Host tests check wall shading, roof height, optional planar shadows and rejection above the shared mesh budget. The rendering path uses the existing primary D24S8 depth attachment.

**M78k.** In Mir Lab choose Map only, Flyover and Replay. A 16-second replay moves the shared map center along the selected route, adjusting scale with altitude and preserving north up. Touch or Stop interrupts playback. The primary pane draws the altitude ribbon. The flat pane remains a reference. Missing heights, reversals, late ticks and invalid projections have focused regression tests.

**Verification through `ee899e36`.** Sequential Opus High and Neon High reviews covered the projection, mesh and 3D pipeline. The [Android emulator comparison](../benchmarks/mir/README.md#stage-9-perspective-checks) checked zero tilt, buildings and interruption. The [Honor replay](../benchmarks/mir/README.md#honor-perspective-checks) covered zero tilt, zoom, panning and three complete flights. The perspective and terrain passes now clear the entire surface to the theme background.

The local run passed 103 native tests in each of Debug and Release, 333 Mir JVM tests with JNI and Skiko, 11 support tests and 275 Mir iOS simulator tests. Bmaps passed 719 Android host tests, 3 app unit tests, 154 Android 16 instrumentation tests and 745 iOS simulator tests. Substituting Lab reports for map-engine and viewer brought the host and simulator totals to 836 and 862 respectively, excluding the 3 app unit tests. The profiles share tests.

#### Motion and streaming

The [Honor baseline](../benchmarks/mir/README.md#honor-motion-baseline) motivates testing a speed-dependent release curve. Mir supplies the trajectory and Bmaps controls the [Lab experiment](9_MAP_ENGINE.md#vector-diagnostics-and-inspection). The [Honor trial](../benchmarks/mir/README.md#honor-inertia-trial) showed shorter travel after slow releases and greater variability on fast throws, including one boundary stop. The [release replay](../benchmarks/mir/README.md#honor-release-replay) checked direction, touch interruption and pinch on Honor. The [Honor](../benchmarks/mir/README.md#honor-worker-comparison) and [CPH2645](../benchmarks/mir/README.md#cph2645-worker-comparison) worker trials both found faster batch completion at eight concurrent paints, with a slower first paint and no established pacing benefit. Both used the pre-priority loader. The default gesture policy remains unchanged. See the startup decision below for current concurrency limits.

Focused checks on 2026-12-20 passed for `FlingTrajectoryTest` on JVM and iOS simulator, `MirGestureTest` and `VectorLabStateTest` on Android host and iOS simulator, and `VectorLabDisplayTest` on Android host. After the dispatch and zoom changes, `MirGestureTest`, `MirSessionBridgeTest` and `MirTileFramesTest` passed on Android host and iOS simulator (80 each). Four further Honor zoom runs, one per worker limit, logged a partially faded incoming tile with 15 backdrop draws, then 12 incoming draws with no backdrop or fade. These are pre-submission observations. Cross-device replay, measuring input latency and coverage, and owner evaluation remain open in [Stage 7.3](plans/NATIVE_MAP_RENDERER.md#stage-73-motion-and-tile-streaming).

**7.3.6.1.** Gemini Neon High and Claude Opus passed the revised [queue audit](plans/NATIVE_MAP_RENDERER.md#adaptive-parallelism) after identifying a cancellation race and missing ownership rules. At `ce1cadb8`, Android host checks passed for MirTileFrames, TileSession and MapPresentationProfiler (43 tests). The initial Mir JVM filter found no stream tests without a JNI host build. With [host JNI enabled](../mir/MOBILE.md), TileStreamLifetime and TileStreamReview passed (7 tests). This review covers the audit only.

**7.3.6.2–3.** A returning tile now waits for cancellation to drain. Optional [per-pane profiling](9_MAP_ENGINE.md#renderer-profiling) records source, preparation and upload counters. The focused run passed 58 map-engine tests each on Android host and iOS simulator plus six Android host Lab diagnostics tests. New device traces, controller validation and owner acceptance remain pending.

**7.3.7.1–3.** Mir now accepts an optional [shared budget](../mir/README.md#shared-tile-capacity) for low-level and managed streams. The Bmaps adapter can use it without adopting a second scheduler. The focused Mir run passed 23 tests each on JVM with JNI and iOS simulator. Gemini Neon High passed the integration review. Claude Opus found a dense dispatcher bypass and passed the corrected implementation after a regression test reproduced it. Android host and iOS simulator checks passed after the cap and retry fixes.

**7.3.7.4 (fixed trials).** [Mir Lab](9_MAP_ENGINE.md#vector-diagnostics-and-inspection) exposes independent dense preparation and request limits. The [28 Honor trials](../benchmarks/mir/README.md#honor-fixed-admission-trials) at `c5c0fdc2` isolated preparation and request limits. The fixed 4/4 setting shortened median CPU completion with little change to median first paint on this fixture. Device acceptance remains open.

**7.3.8.1 (policy).** The isolated [C++ capacity rule](../mir/native/include/mir/tiles/capacity.hpp) passed the host CTest and follow-up reviews by Gemini Neon High and Claude Opus. A local replay used the 420 ordered paint returns in the Honor fixture to decrement 15 outstanding jobs per run. It checked the first ramp, demand clamp and idle reset only. The trace has no comparable feedback windows. No measured benefit, display time or adaptive performance can be inferred. The internal Kotlin binding passed focused JVM/JNI and iOS simulator tests including stale generations and invalid input. Sustained trials and rollout remain open.

**7.3.8.2 (startup only).** The owner selected [adaptive startup](9_MAP_ENGINE.md#tile-loading-and-transitions) as the Bmaps default for dense vector maps on 2026-12-20. The host chooses a processor-based ceiling and feeds first useful completion to Mir. Focused JVM/JNI and iOS simulator checks covered the ramp. The simulator also exercised dense preparation and release for a subsequent session. The [Honor crossover](../benchmarks/mir/README.md#honor-adaptive-startup) shortened batch preparation against Standard but did not establish a first-paint or pacing advantage. The [64 phone runs](../benchmarks/mir/README.md#phone-adaptive-startup) on CPH2645 and SM-S9210 also showed shorter batch preparation versus Standard. First-paint differences were inconclusive. Fixed 8/8 was fastest for zoom and had more long gaps on CPH2645. Movement and zoom feedback, resource safeguards, sustained testing and full Stage 7.3 acceptance remain pending.

After the default changed, focused Android host and iOS simulator checks passed in normal and Lab profiles. On CPH2645 the isolated release harness with `mir.lab=false`, no inspection and no explicit worker choice reported Adaptive, two paints before the first return, peak four and a complete 21-tile plan. SM-S9210 was unavailable for this follow-up.

**7.3.8.3–5.** The opt-in [motion feedback trial](9_MAP_ENGINE.md#tile-loading-and-transitions) sends active submission windows and useful completion rates to Mir. Focused Android host and iOS simulator checks covered pressure caps and recovery. The default retains startup adaptation. Both adaptive modes honor device pressure. After independent Gemini Neon High and Claude Opus review, focused Lab Android host and normal iOS simulator checks covered concurrent startup panes, pre-read limits, capture buffer wrap and active stalls. Android host tests also cover the upload recovery delay and shared limit display value.

**7.3.8.6–7.** Gemini Neon High and Claude Opus reviewed the cumulative admission changes and follow-up. Both kept rollout open. The [Honor measurements](../benchmarks/mir/README.md#honor-motion-feedback) include a fixed 2/4/8 by 4/8 comparison and a ten-minute session on the pre-review build. The shared grant is released on load cancellation in the loader's non-cancellable cleanup and also on session close. The tested byte allowance always fits at least one bounded output. Upload backpressure uses a recovery delay. Performance on saved packages remains unverified.

**7.3.9.** Android host tests cover missing neighbors during same-scale pans and returning sharp textures.

**7.3.10.** Android host and iOS simulator checks cover same-name roads, rotated extensions, collision priority, partial arrivals and screen obstacles. A [settled image comparison](../benchmarks/mir/README.md#honor-label-parity) on Honor exposed completion-order bias. After the fix, two startup runs, Feedback and fixed 2/4 produced identical crops.

**7.3.11.** Mir streaming and the Bmaps adapter now use the same arrival curve and preparation budget implementation. Mir JVM stream tests and Bmaps Android host checks passed. Bmaps retains its own request queue. Full [TS6](plans/MIR_TILE_STREAMING.md) replacement still requires comparison of labels, selection, memory and latency on equivalent scenes.

**7.3.12.** The [post-review Honor trial](../benchmarks/mir/README.md#post-review-comparison) did not establish a pacing benefit. Keep CPU, adaptive startup and the existing gesture default. Motion feedback and adaptive inertia remain Lab options. [Focused checks](../benchmarks/mir/README.md#focused-motion-checks) passed on JVM, Android host and iOS simulator. The simulator verifies functionality. The device replay used packaged assets. Repeat with saved maps, correlated input and displayed coverage, cancellation counts, sustained load on the revised build and owner evaluation before closing acceptance.

**Raster and multi-layer startup.** The Bmaps loader now applies the same preparation rules to all tile grids. The [Honor raster comparison](../benchmarks/mir/README.md#honor-raster-startup) covers JPEG and JPEG with a translucent PNG overlay. Focused Android host and iOS simulator checks passed for the normal and Lab profiles. An additional iOS simulator comparison verified identical RGBA, opacity and placement for both layers. The initial raster trials showed longer zoom preparation. A simulator regression test caught a restart at two workers despite complete overlapping coverage. The updated loader reuses that coverage signal across all tile types. The device replay used memory-backed sources. Large saved maps and sustained load remain separate checks.

**Rapid zoom-out and pan.** The [transition changes](9_MAP_ENGINE.md#tile-loading-and-transitions) passed 82 focused Android host and 82 iOS simulator checks. Mir passed 22 JVM texture cache checks. On CPH2645 an isolated ARM64 debug harness served opaque 256 px PNG tiles after 45 ms. From scale 16 it requested 32, 64, 128, 256, 512, 1024, 16, 128 and 16 at 850 ms intervals. For each 11 s screen recording at 540 × 1188, reduce the central 480 × 800 crop to 48 × 80 grayscale and inspect rows 23–64 to exclude system overlays. Seven of 247 captured frames at `48a5143e` exceeded 8% dark samples (gray below 80), peaking at 99.8%. The revised runs had zero such frames out of 247 and 226, and zero out of 222 with three additional 610 px swipes over 120 ms each. These synthetic recordings can miss presentations. Live OpenStreetMap, large saved packages and owner acceptance remain open.

**Stage 7.3 private builds, 2026-12-20.** Revision `66e00c68` passed the host, simulator, native and Android instrumentation suites, including 154 tests on an Android 16 ARM64 emulator with SwiftShader. Normal iOS 1.13 (119) passed archive and distribution checks and reached `IN_BETA_TESTING` for the existing internal group. No external review was requested. The [private ARM64 release](9_MAP_ENGINE.md#mir-lab-offline-comparison) with compressed JNI libraries and no test-only flag passed signature and normal profile checks. It updated an earlier Lab APK and launched on the emulator without a test installation override. APK SHA-256 `dc9d26447e2284272949a37b175d7ec93774e8dba457341a217b9fe4037b69c3`. IPA SHA-256 `3943be0c1468d0135ec59a671cf7d2ce3728a8482b18d249982ba78ee6661080`.

**Offline downloads, 2026-12-20.** Revision `e6eaf495` uses [shared provider behavior](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability). Android host and iOS simulator checks covered every built-in style, an additional layer, a 5,461-tile vector fixture and a resumed byte counter at 50 MB. The compressed ARM64 APK updated the previous private build without a test installation override. On a clean Android 16 emulator the OSM area selection enabled Download map. No bulk download was run against a live provider. TestFlight 1.13 (120) reached `IN_BETA_TESTING` for the existing internal group. APK SHA-256 `289a0c528b4dbd477de128a512da854bb167ecd4c52177b28eb9d7944ed20d92`. IPA SHA-256 `34276d4ff573cdc759a6c1053facace7f21bb99a348be48a1f39cb81a8579cc5`.

#### Vector rendering and acceptance

**Stage 7.2.12 closed on 2026-12-19 with a retain decision.** The owner accepted Stage 7.1 CPU as the default. Keep Indexed opt-in in Mir Lab. Gemini Neon High reviewed integration, fallback and performance evidence. An Android host regression test reproduced a single-view path override during paired comparison. The adapter now ignores that change while both panes are open. Focused Lab and viewer checks passed. The [Mir examples](../mir/README.md#vector-tile-decoding) show indexed packing, texture fallback, paired submission and picking. Phone and simulator captures used `043f42ec`, Honor used `b9fa93da`. The paired guard at `32155cec` was verified separately on the host. Gemini Neon High reviewed the Honor results and the guard and found no blockers to retaining CPU.

The [Honor arm64 release comparison](../benchmarks/mir/README.md#honor-rollout-comparison) and [CPH2645 comparison](../benchmarks/mir/README.md#cph2645-controlled-replay) cover 96 trials each. On Honor High, median presentations/s fell from 57.24 to 52.21 with Indexed, and Small High fell from 56.68 to 34.31. On both devices High CPU usage decreased with Indexed, while submission p95 and end PSS increased. Neither path reached 59 presentations/s. Even the CPU reference exceeded 33.4 ms on some frames. Per-frame logging and polling may affect these results. The [24 interrupted swipe trials](../benchmarks/mir/README.md#interrupted-motion-on-cph2645) on CPH2645 exposed more long intervals during short gestures. Their inertia and endpoints varied. On Honor both paths recovered the same Dense High pixels after a surface replacement.

The [iOS Debug simulator comparison](../benchmarks/mir/README.md#offline-fixture-and-simulator-comparison) and Android stills show differences even with fallback. Visual parity remains unproven. This decision rejects promotion. Reconsider only after isolating image differences, reducing fallback and dual upload costs, and testing sustained timing and recovery under memory pressure. Hardware GPU timings and energy remain unknown. The timing hosts used local payloads, with the separate [BM-13](KNOWN_ISSUES.md#bm-13) check covering real package startup.

**Stage 7.2 implementation and host evidence.** The [indexed vector path](../mir/README.md#vector-tile-decoding) has Android and iOS submission adapters. [Mir Lab](9_MAP_ENGINE.md#vector-diagnostics-and-inspection) offers CPU, Indexed and Split on automatic online and saved vector maps. Stage 7.1 remains the default. The [host preparation probe](../benchmarks/mir/README.md#indexed-tile-preparation) packed 419 of 425 requests. Host checks cover cache pressure, device generations, clipped polygons, directed winding, opaque road expansion, feature styles, label placement, POI filtering, selection and diagnostic state. The geometry test compared triangle coverage with Stage 7.1 at 512 × 512 sample centers for two axis-aligned ring fixtures. The bgfx Noop tests exercised submission, rotation, stale owners, missing tiles and restart. On 2026-12-19 the owner reported no material visual difference on Mir-Vector-Honor in Android Lab release A / B on the Honor ROD2-W09. During roughly 120 seconds of manual comparison, SurfaceFlinger recorded 3,204 new presentations on the shared map surface. Excluding 13 gaps over 200 ms as possible pauses gave median and p95 intervals of 16.63 and 33.26 ms. The cutoff can hide stalls. The 149 available diagnostic samples within the run reported 1,600 indexed tile draws and zero fallback draws in B. Paired submission p95 was 16.81 ms. This observation covers one map and device. This earlier observation did not measure GPU time.

**Android offline check on 2026-12-19.** On CPH2645 the existing 81.2 MB OpenFreeMap package with elevation passed full verification. It contains 1,122 tiles at z13 and 4,355 at z14. The package remains in the ordinary Android app (`bes.max.bmaps`). The Lab test temporarily used the same application ID and signing key. The ordinary arm64 release was restored and reopened in portrait. No package copy was saved to the repository or Mac. Preserve app data and reuse this package where available. It exceeds the current [download limits](12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas). The original viewer produced no overview at minimum zoom. With the larger downsampling factors the same package filled its footprint in approximately seven seconds without input and remained visible after zooming back out. The last cold launch showed partial coverage by 1.77 s and full coverage by 7.38 s in sampled screenshots. The initial defect was an empty tile plan, not an established SurfaceView failure. The [regression test](../core/map-engine/src/commonTest/kotlin/bes/max/bmaps/core/mapengine/MirTileFramesTest.kt) failed with zero reads before `3cd43050`. The updated viewer wraps Lab controls on narrow screens (`2c6944f0`), verified in portrait. Android host tests passed for map-engine (236) and viewer (147), plus four Python Lab integration checks.

The [opening scale experiment](../benchmarks/mir/README.md#cph2645-opening-scale-experiment) on CPH2645 reduced median time to sampled coverage from 6,282 ms at fit to 502 ms at 12.52× by showing a smaller area. The probe changed only the initial scale and added measurement hooks. The ordinary viewer still fits the map.

**BM-13 verification at fit.** The [six release trials](../benchmarks/mir/README.md#cph2645-overview-at-fit) reduced median center coverage from 4,627 to 1,213 ms and total sampled coverage from 6,240 to 3,707 ms on the same phone and package. The app retained its camera and storage policy. The original installed APK was restored and its digest verified. The ordinary arm64 release built successfully with the changes. Focused map-engine checks passed on Android host (31) and iOS simulator (19). Mir passed 30 JVM and 30 simulator checks plus the native contour test.

The independent [Mir streaming API](../mir/README.md#streaming-tiles) has experimental
low-level, managed and Compose entry points. Gemini Neon High reviewed the initial stream
implementation. Follow-up tests cover page identity, odd edge sampling, pressure and
missing addresses. A synthetic 33 × 34 overview exercised 1,122 reads and 25 pages.
The ordinary Bmaps viewer still uses its existing adapter. The phone improvement above uses the existing adapter and Mir native vector filtering. Migration to the streaming API remains separate. The [synthetic camera replay](../mir/COOKBOOK.md#verify-density-selection-and-overview-delivery)
covers the existing fit, zoom and return scenario. The focused run passed 19 tests on
JVM and 19 on the iOS simulator. Portable and mobile temporary repository consumers passed.
The existing Bmaps adapter passed 30 Android host tests with the command below. Matched
real content, codec and layer parity, labels, picking and release measurements remain open.

```sh
./gradlew --offline --console=plain --max-workers=2 -Pmir.lab=false :core:map-engine:testAndroidHostTest --tests '*MirTileFramesTest' --tests '*MirLayerParityTest'
```

**Tile arrival checks.** An instrumented CPH2645 release showed intermediate surface colors during [tile fade-in](9_MAP_ENGINE.md#map-api-and-engine-limits) at fit and at 12.52×. Two requests for other starting scales opened at fit and were excluded from scale comparisons. The original APK was restored and matched its SHA-256. Subsequent host checks covered backdrop retention, preview promotion and reprojected camera flags after review. The final fixes still need device and iOS visual acceptance. These checks are separate from the pre-animation scale trials.

The [exploratory Android measurements](../benchmarks/mir/README.md#cph2645-offline-sample) used a release Lab build before the control layout fix. Each run restarted the process for each mode, checked the same center after five zoom steps and repeated two opposing swipes and a zoom in/out three times per mode. Each run lasted about 11 seconds. SurfaceFlinger intervals exclude gaps above 200 ms (5–8 per run), which may include stalls. CPU is process time relative to one core. PSS is one end sample. Submission timings and draw counts come from sampled diagnostics.

| Detail and path | Presentations | Interval p95 ms | Submission p95 ms | CPU | PSS MiB | Indexed / fallback draws |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| High CPU | 555 | 22.19 | 13.63 | 114% | 229 | — |
| High Indexed | 424 | 22.20 | 16.40 | 92% | 270 | 410 / 168 |
| Economy CPU | 540 | 11.10 | 13.65 | 87% | 200 | — |
| Economy Indexed | 497 | 22.20 | 14.79 | 83% | 137 | 121 / 66 |

These short runs include gesture inertia and pauses. The indexed path reduced measured CPU usage but showed no consistent pacing advantage. The earlier series drifted between runs and is excluded. The counts above cannot establish FPS or missed frames. Use the controlled trials above for the rollout decision.

**Online gesture sample.** On Honor, SurfaceFlinger reported 304 map presentations in High detail and 419 in Economy over four approximately two-second pinch gestures per mode. The p95 intervals within gestures were 49.89 ms and 33.26 ms respectively. High detail ran first. Cache warmth, live networking and the debug runtime limit comparisons. This sample excludes first-frame response and idle gaps.

**Stage 7 integration.** The ordinary offline viewer now supports the [local MVT profile](9_MAP_ENGINE.md#offline-vector-tiles). The native and Kotlin paths are implemented. Broader visual acceptance, sustained pacing and visual parity on iOS remain open. Geometry outside the [supported budgets](../mir/README.md#vector-tile-decoding) may be rejected.

**M78c.** Host replay covers ordered hybrid commands, opacity and picking during motion. Gemini review led to shared color textures and foreground admission before inserting the [Lab vector layer](9_MAP_ENGINE.md#mir-lab-offline-comparison). A test verifies the shifted path hit ranges under pressure. The Honor ROD2-W09 displayed four adjoining MVT tiles above the Blue Marble raster and below hybrid markers. A pan and ten two-pointer zoom gestures exercised that combination.

**M78b.** On the iOS simulator, a real SQLite database with raw PBF survived standalone import, transfer, reopen and read. The fixture rejects a malformed tile and a file with only unknown geometry. The existing raster transfer round trip passed. On Honor, the Android system picker imported a local 16-tile gzip MBTiles sample generated from Natural Earth country boundaries at levels 5 and 6. The saved map reopened after an application update and a cold launch. All ten injected pinch gestures completed. The central region retained visible content across 202 recorded frames. Screen capture does not establish presentation latency or a frame-rate guarantee. A separate arm64 debug APK with the INTERNET permission removed reopened the saved map and displayed boundaries and names on a cold start. Device networking remained enabled.

**M78a.** Host fixtures check shared fragment corners through 180 camera poses, half-open anchor ownership and disjoint source mesh clipping. Device sample frames show continuous coverage. A regression test ensures overlapping triangles cannot retire zoom fallback prematurely. Pixel-level seam acceptance is pending.

**Honor pacing sample.** On the isolated offline arm64 debug APK, four continuous two-pointer gestures (two zoom-ins and two zoom-outs of about two seconds each) yielded 302 distinct SurfaceFlinger presentation timestamps for the map SurfaceView. Restricting intervals to consecutive presentations within each gesture excluded inter-gesture pauses and initial response time. The 298 intervals had a median of 16.63 ms, p95 of 49.89 ms and maximum of 66.53 ms. This short run does not establish sustained release performance.

**M78.** A native replay checks 100 translated frames, overlap priority, wrap copies and input reordering. The mobile viewer projects upright point names from the displayed grid and removes overlaps with a separate bounded pass. The mobile pass retains visible names across changes in tile order, rotation and minor anchor rounding. Host tests check that removed anchors disappear. The native placement implementation remains separate.

**M77.** JVM tests exercise combining marks, Arabic direction, halo alpha and bounded label sizes. Native host tests cover atlas reuse, delayed release and image cache regression cases. Honor displayed country names as whole-label textures. Packed glyph atlas submission is still separate.

**Stage 7, M76a.** Host fixtures cover typed rule evaluation, property matching, zoom boundaries, draw ordering and unsupported rules. JSON style import remains outside this subset.

**Stage 7, M76.** Host fixtures cover polygon holes, open line joins, clipping and ordered mesh batches. Device sample frames cover polygons and boundaries. User image acceptance remains pending.

**Stage 7, M75.** The internal [MVT decoder](../mir/README.md#vector-tile-decoding) passed focused host fixtures with AddressSanitizer and UndefinedBehaviorSanitizer. Android NDK syntax checks passed for API 29 on arm64, ARMv7, x86 and x86_64. Host tests exercised mixed raster and vector scheduling, projection, revision changes and cache reservations. The Android lab and ordinary offline viewer use the same decoder. The focused 14-test selection passed with ASan and UBSan.

**Stage 6.7.** The [offline viewer](13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-rendering-and-lifetime) supports edge positioning and optional rotation. [Object creation and browsing](15_ANNOTATIONS_AND_GEOJSON.md#creation-and-drawing) use separate entry points. [Normal and Lab profiles](9_MAP_ENGINE.md#mir-lab-offline-comparison) have explicit build commands. Gemini Neon High reviewed camera and package handling, then viewer integration. The initial headless review returned no findings because the CLI denied a tool call. Direct patch input produced both reviews. Early integration runs stopped on unresolved camera functions during concurrent edits and misplaced interaction options. The normal Android host run passed 112 tests after switching back from Lab. Kotlin reported an incremental classpath lookup failure for RasterTileFormat during that switch, but compilation and the test task succeeded. The Lab run passed 36 tests, including 27 repeated checks. The standalone Mir run passed two camera tests. The package helper and documentation suites passed 23 and 17 tests respectively. Device acceptance and iOS simulator verification remain pending.

**Stage 6.7 TestFlight.** The normal iOS Release 1.13 (118) from `0f24b14` passed archive and IPA checks for identity, signature, arm64 symbols, privacy manifest and exclusion of Mir Lab. The IPA contained 36,910,682 bytes with SHA-256 `f0ad26a3abe07ec73bd2b2e8123dda6b0f9305e6c326f67a356afe103c25250b`. App Store Connect processed the upload. With the approved `usesNonExemptEncryption=false`, TestFlight reported `IN_BETA_TESTING` and confirmed access for the existing internal group. External review was not requested.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew --offline --console=plain --max-workers=2 -p mir :mir-core:jvmTest --tests '*CameraBoundsTest'
./gradlew --offline --console=plain --max-workers=2 -Pmir.lab=true :feature:viewer:testAndroidHostTest --tests '*MirLabLayerTest' --tests '*ManualCoordinateTest' --tests '*AnnotationEditorTest'
./gradlew --offline --console=plain --max-workers=2 -Pmir.lab=false :feature:viewer:testAndroidHostTest --tests '*AnnotationEditorTest' --tests '*ViewerViewModelTest' --tests '*Drawing*Test' --tests '*MapObjects*Test' --tests '*Coordinate*Test' --tests '*MapPosition*Test' --tests '*OfflinePyramidTest' --tests '*CalloutLocationViewModelTest' :core:map-engine:testAndroidHostTest --tests '*MirInteractionTest' --tests '*MirGestureTest' --tests '*CameraControllerTest' :core:datastore:testAndroidHostTest --tests '*DataStoreUserPreferencesTest'
(cd scripts && python3 -B -m unittest test_build_mir_profile test_check_mir_apk test_check_mir_lab_assets)
python3 -B -m unittest discover -s scripts -p 'test_check_docs.py'
python3 -B scripts/check_docs.py
python3 -B scripts/license_headers.py
git diff --check
```

**Stage 6.4.** The standard app and optional Mir Lab use Mir. Bmaps owns gestures, package access and bounded recovery. Rotation gestures default to off. The prior dual-renderer revision remains the source rollback point. Before review fixes the standard and Lab Android host runs passed 545 and 644 tests respectively, with overlap. Both viewer test sources compiled for the iOS simulator. See [candidate evidence](../benchmarks/mir/README.md#stage-64-migration-check). The final signed arm64 Lab APK opened the 248.7 MB offline map on Honor. A two-pointer gesture with twist zoomed without rotating the map. Both Lab panes followed shared camera commands, and the photo stack advanced to the second photo. Owner acceptance remains open.

**Stage 6.6.** [Mir source profiles](../mir/README.md#connecting-mir) use the same defaults in standalone and composite builds. The [Bmaps adapter](9_MAP_ENGINE.md#map-api-and-engine-limits) uses the public Compose surface host and Mir’s GPU frame preparation. Bmaps retains package lifetimes, camera policy, marker admission and gesture handling. The local Maven configuration includes the graphics and Compose artifacts. Publication, final linkage, application assembly, device performance and owner acceptance for this revision remain unverified.

Focused host checks passed with JDK 21 from the repository root.

```sh
./gradlew --no-configuration-cache --offline --console=plain --max-workers=3 -p mir -Pmir.mobile=false -I verification/bootstrap.init.gradle.kts :mirStandaloneSmoke :mir-core:jvmTest --tests "*GraphicsFrameExampleTest" --tests "*TextureSlotCacheTest" :mir-compose:jvmTest --tests "*MirSurfaceMapTest" --tests "*MapCompositionTest" --tests "*ComposeCookbookTest"
./gradlew --no-configuration-cache --offline --console=plain --max-workers=3 -I mir/verification/bootstrap.init.gradle.kts :mirCompositeSmoke :core:map-engine:testAndroidHostTest --tests "*MirInteractionTest" --tests "*MirSlotCacheTest" --tests "*MirGestureTest" --tests "*MirGeometryTest"
```

The first invocation exercised 24 JVM tests. The second exercised 50 Android host tests. These runs cover frame staging, packing, ordered composition, gesture handling and the shared hit-test geometry. The device evidence below predates this change.

The following configuration, artifact fixture and documentation checks passed. The renamed composite resolves the public Compose dependency through a build named `atlas`. The publication checks use temporary configurations and synthetic packages. They do not produce or install release binaries.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export GRADLE="$PWD/gradlew"
for option in mobile renderer compose
do
  ./gradlew --no-configuration-cache --offline --console=plain --max-workers=3 "-Pmir.$option=false" -I scripts/check_mir_profile.gradle :verifyIncompatibleMirProfile
done
python3 -B -m unittest mir.verification.test_build_profiles mir.verification.publication_test
python3 -B -m unittest scripts.test_mir_surface_session scripts.test_mir_boundary
python3 -B -m unittest discover -s scripts -p 'test_check_docs.py'
python3 -B scripts/check_docs.py
python3 -B scripts/license_headers.py
python3 -B scripts/check_mir_kdoc.py
```

**Stage 6.5.** Native files are grouped by domain. Compatibility headers preserve consumer includes. Both moves passed 42 native tests, with the same 41 exported C and JNI names in the host build. Mir provides [ordered layers and marker transactions](../mir/GUIDE.md#layers), a Compose host and [executable examples](../mir/COOKBOOK.md). A 100,000-marker edit is covered by a host test. Submitting or projecting a full scene still traverses its objects. The portable and mobile publication checks passed in isolated local repositories. Dokka generated the combined reference. The public Kotlin check covered 381 declarations in 36 files. No physical iOS run was performed.

**Migration baseline (M61p).** Revision `2d55b9e` preserves the dual-renderer source with [matched measurements](../benchmarks/mir/README.md). At that revision the standard build and the switchable offline viewer start on MapComposeMP. Online, tracking and offline sessions can replace failed Mir instances with the reference adapter. Activity review also uses the empty raster session. The adapter owns legacy window fitting, callout registration and the dispatcher shutdown workaround. Release variants, lab controls, package checks and two Android JNI bridges depend on the host configuration. Preserve package coverage, editor drafts, selection, camera and recording during recovery. Use the archived revision for historical comparisons. Physical iOS acceptance remains pending.

**Stage 6.3, 2026-12-17.** M61m–o add the [standalone scene API](../mir/README.md#standalone-scene-api), [scene motion](../mir/README.md#scene-motion) and [hybrid transitions](9_MAP_ENGINE.md#mir-lab-offline-comparison). Mir remains opt-in. The native suite passed 42 tests. The standalone scene and Compose checks passed 16 JVM tests with only `mir.compose` enabled. The comparison viewer passed 123 focused Android host tests and compiled its iOS simulator tests. The default configuration passed 19 focused Android host tests.

A local arm64 comparison build on Honor ROD2-W09 ran a two-pointer zoom in and out with 1,000 objects, Hybrid and clustering enabled. After review fixes SurfaceFlinger recorded 63 and 62 frames with median intervals of 16.6 ms in both directions. The p95 intervals were 16.6 ms for zoom in and 33.3 ms for zoom out. The selected composite photo stayed on page 2 through a separate zoom in and out. This smoke check does not establish a performance improvement or user acceptance.

**Stage 6.2 comparison candidate, 2026-12-17.** M61i–l implement [retained marker queries, geometry reuse and idle handling](9_MAP_ENGINE.md#mir-renderer). The [large-scene comparison](../benchmarks/mir/README.md#stage-62-large-scenes) includes dense and grouped 100,000-object runs. The native cluster index also passed an exploratory one-million-member query and 990 subqueries. The renderer still caps a marker layer at 100,000 records. The dense scene remains below the smooth-motion target. M56 synchronized input and overlay measurements remain open.

Both complete Bmaps host configurations ran with fresh test tasks. Standard passed 525 tests, Mir Lab passed 635, with overlapping coverage. Standalone Mir passed 144 JVM tests with JNI and Skiko, 41 native tests with raster fixtures, and seven additional bgfx tests in each of Debug and Release. Mobile graphics host checks, property and photo replays, and Python suites passed. On the iPhone 17 simulator, 48 focused map-engine tests passed. These checks do not establish physical iOS performance or owner acceptance.

**Stage 6.1 comparison candidate, 2026-12-17.** M61a–h extend bgfx-backed Mir across the [camera and online renderer](9_MAP_ENGINE.md#mir-lab-offline-comparison), [offline viewer](13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-rendering-and-lifetime), editing and [tracking](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui). MapComposeMP remained the ordinary offline default. The Direct experiment stays paused. The candidate has no TestFlight release or owner acceptance yet.

Focused comparison checks covered 157 map-engine, 13 constructor and 185 viewer Android host tests, including up-to-date Gradle results. A separate run without Mir flags passed 76 focused Android host tests. Viewer tests compiled for the iOS simulator. The arm64 Android release installed over the existing Honor build. On a real 248.7 MB offline package, switching to Mir retained the center. A two-pointer zoom and clockwise turn followed by the inverse gesture restored north-up. The iPhone 17 simulator Debug build opened the library. Physical iOS, on-device photo selection, live recording, provider failover and saving edits on user packages remain unverified. Host fixtures cover simulated recovery, editing and navigation. Large-scene measurement belongs to Stage 6.2.

**Stage 5.2 comparison builds, 2026-12-17.** [Mir Lab and the offline renderer switch](9_MAP_ENGINE.md#mir-lab-offline-comparison) are opt-in. The normal distribution still uses MapComposeMP. The lab can query 100,000 points before applying its display budget. The ordinary viewer uses existing saved annotations and its own clustering rules. The standalone native cluster test passed at 100,000 and 1,000,000 records, including membership and narrow queries. A million points on mobile remains exploratory.

Using the comparison flags below, Android host tests passed for the viewer (112 including Mir Lab, viewer state, annotation editor and renderer switching) and engine (136 including Mir, profiling and marker layer). The JNI host run passed 20 cluster tests. The debug APK passed the Mir ABI and lab asset checks. A separate standard Android build passed the legacy APK and lab media exclusion checks. The iOS simulator build and UI smoke test passed, including photo paging, split and pinch. No physical iOS result is available.

On Honor the comparison build opened the existing 248.7 MB offline package with Mir. The 100,000-object showcase reported zero omitted members after adaptive grouping, down from 13,387. To reproduce, open Blue Marble in portrait at the starting camera, choose Single Mir, All markers, 100,000, Hybrid and enable clusters. The display limit is 160 nodes. List and spider showed IDs 284, 596 and 972 on Honor. Selecting 284 opened its card and left two grouped members. A single debug replay on Honor reported Compose interval p95 of 16.6 ms for raster, 49.9 ms for 10,000 dense points, 149.7 ms for 100,000 dense points and 49.9 ms for 100,000 clustered objects. These measurements concern requested workloads with different admission limits. They do not prove GPU presentation or acceptable performance. Two additional short Mir SurfaceFlinger pan samples on the 1,000-object showcase at 60 Hz recorded p95 intervals of 66.5 and 49.9 ms (13 and 16 frames respectively). The dense case still stalls. The owner accepted the Stage 5.2 comparison functionality on 2026-12-17. M56 remains open for isolated release runs across backends and cache states, latency, drift, recovery, memory and power checks. Any measured exceptions still require separate approval.

**Stage 5.2 delivery.** The owner requested TestFlight distribution of 1.13 (117) from `5d8893d`, including the rapid zoom fix. The Release archive passed the Mir Lab archive check. The exported IPA passed signature, identity, arm64 UUID, privacy manifest and asset checks. SHA-256 was `cb662404ae89d31b46b986089022dfe38e87bd1b4184dc82aa1b7616894c7797`. App Store Connect processed 40,990,455 bytes as `VALID`. With the approved `usesNonExemptEncryption=false`, TestFlight reported `IN_BETA_TESTING` and confirmed access for the existing internal group. External review was not requested.

A per-invocation Gradle override enabled `:androidApp:assembleRelease` with the four lab flags, arm64-v8a filtering and compressed JNI libraries. This private Android test APK uses R8, resource shrinking and the existing debug signing configuration. It requires API 30. The 15,940,938-byte APK passed signature, alignment, arm64 ELF, Mir JNI, DEX and lab asset checks. SHA-256 was `62e215f3eea96cf1a8bbd4581e9301b50aa8d93c5eabe1aa5fc321da4765425a`. The release APK was installed in place on Honor for the short baseline below. The default build configuration is unchanged.

**Stage 6 implementation, 2026-12-17.** M57 pins graphics choices in the process recovery host and invalidates affected surface work on coordinated reconstruction. Direct availability defaults to false. Standard Mir builds use bgfx. The focused Mir sample JVM recovery suite passed 19 tests, including persisted crash protection and restart-only Vulkan overrides. The Bmaps engine host checks, Android debug assembly and iOS simulator test compilation passed again after the fix.

Claude Opus and Gemini Neon High reviewed M57 and M58 sequentially. M58 generates Vulkan SPIR-V, GLES 3.0 and iOS Metal source with [reflected resource bindings](../mir/GRAPHICS.md#direct-graphics-shaders). Five Python tests, SPIR-V validation, a host GLES binding double and Android API 29 arm64 compilation passed. The local Xcode installation lacks Metal Toolchain. Metal compilation, on-device pipeline reflection and real GLES driver binding remain unverified. M59 runs the [direct Vulkan reference scene](../mir/GRAPHICS.md#direct-vulkan-reference-scene) in a separate Android debug process. On Honor ROD2-W09, Vulkan reported 270° rotation for a 1920×3000 window. The first capture exposed distorted grid spacing. After applying the matching pre-rotation and swapping the buffer axes, the [PixelCopy capture](../benchmarks/mir/graphics/direct-vulkan-honor.png) passed the original grid, center and blend checks. Khronos validation was loaded, 120 submissions completed and the scene stopped with no validation messages. The vendor loader separately logged a permission warning when setting the Vulkan version. This is a functional check.

M60 adds [opt-in Android Vulkan raster batches](../mir/GRAPHICS.md#android-vulkan-comparison) to Mir Lab. The Honor debug sample repeated the grid check and passed the [raster capture](../benchmarks/mir/graphics/direct-raster-honor.png) checks for clipped quadrants and transparency. M61 exercised a shared device with two independent swapchains in the sample. The second viewport resized from 1920×1500 to 1920×1125 and reattached while the first kept rendering. After injected device loss both windows reached 120 submissions in generation 2. Khronos validation reported no warnings or errors in those three runs. The comparison viewer still uses a single Mir surface. Full geometry parity, driver fault coverage on additional hardware and production migration remain open.

**M61.1 decision, 2026-12-17.** Pause Direct before M62. The [Honor comparison](../benchmarks/mir/graphics/honor-vulkan-m61.json) used forced Vulkan on both optimized arm64 Mir Lab builds. Each ran five [swipe pairs](../mir/GRAPHICS.md#short-honor-comparison) after warmup. SurfaceFlinger recorded 317 within-swipe intervals for bgfx and 314 for Direct at 60 Hz. Both had p95 16.63 ms, p99 16.63 ms and zero missed refreshes in those windows. The initial screen crops agreed within three RGB levels on 99.994% of pixels, including animated overlays. This check covers one starting view without phase synchronization. It does not establish M05 parity. The preliminary reversed order run also showed no missed refreshes. The final comparison ran bgfx first. Claude Opus and Gemini Neon High reviewed M60–M61 and the comparison sequentially at each checkpoint. Host regressions cover timeouts, stale generations and swapchain reconstruction.

There is no measured benefit sufficient to justify maintaining three custom drivers. Direct also retains CPU copies for resize replay and owns device and swapchain recovery. Keep the opt-in Vulkan path for future experiments. Revisit when a representative workload demonstrates a bgfx limitation or the agreed improvement thresholds. CPU, GPU time, input latency, peak memory, power, high-refresh pacing and 100,000-object performance remain unmeasured in this comparison. Bmaps defaults remain unchanged.

**Stage 6 entry baseline.** The owner requested a short comparison run before direct graphics work and deferred the full comparison. The [Honor release baseline](../benchmarks/mir/graphics/honor-bgfx-52.json) records the packaged Blue Marble starting camera, Single Mir, All markers, 1,000 objects, animated Hybrid, clustering off. Repeat the two recorded ADB swipes in order with a 120 ms settling delay per swipe. Discard history and measure each new SurfaceFlinger sample set separately. Both had 32 presentations at p95 16.63 ms, with a 33.26 ms maximum on the first. The subsequent 50-second lab replay reported Compose interval p95 of 16.6 ms for raster, 33.3 ms for 10k dense, 66.5 ms for 100k dense and 16.6 ms for 100k clustered. Only the implementation was known. Repeat on the same backend with verified admissions for M71. These short observations do not close M56 or authorize migration.

**Mir Lab comparison, 2026-12-17.** The opt-in [offline comparison](9_MAP_ENGINE.md#mir-lab-offline-comparison) has an Android debug build and an iOS device archive configuration. The ordinary app still uses MapComposeMP. Neither the side-by-side display nor the laboratory clock proves renderer parity or M05 performance. Live frame confirmation, full workload parity, physical iOS testing and final renderer parity acceptance remain open.

Focused checks used `./gradlew --no-configuration-cache --offline --console=plain --max-workers=3 -Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true -Pmir.lab=true` with `:feature:viewer:testAndroidHostTest --tests '*MirLab*'` (67 passed), `:core:map-engine:testAndroidHostTest --tests '*Mir*'` (106 passed) and `:androidApp:assembleDebug`. The two Python suites `python3 -B -m unittest discover -s scripts -p 'test_check_mir*.py'` and `python3 -B -m unittest discover -s feature/viewer/src/mirLabTest/python -p 'test_mir_lab*.py'` passed 11 and 4 tests. After a laboratory build, assembling debug with the same Gradle options but no Mir flags passed the legacy DEX and normal resource checks. The initial laboratory APK passed both DEX/JNI and six-file media checks. Its SHA-256 was `7dcb4223cd9824f9bcb2a15cd8fec21af6482478b40aa8e3ec42c2a9eb1d62e5`.

On Honor, an in-place install retained two ready packages. The larger one exposed a 7×8 base-level planning failure. After the overview correction, ten injected two-pointer gestures showed no black center in 1,107 captured frames. A separate 11-second selection recording found the card absent in 251/657 frames before the pointer drawing fix and 0/474 afterward using a dark-pixel threshold. These runs used intermediate builds. The initial candidate split a group of 16 into 10 and 6, subdivided it further, opened a single marker card, kept it open on a body tap and closed it with the dismiss button. No private package or capture is bundled. The iPhone 17 Pro simulator exercised Help, renderer switching, split, photos, pinch and rotation on the bundled map.


The existing App Store Connect record for `bes.max.bmaps.Bmaps` had build 114 on the 1.13 train. Xcode archived version 1.13 (115) for iPhoneOS with all four comparison properties. Local checks verified the bundle, privacy manifest, signed entitlements, matching arm64 dSYM, image credits and asset hashes. The local App Store Connect export with automatic signing and build-number management disabled passed signature verification with debugging disabled and its UUID matched the archive. Export size was 40,476,603 bytes, SHA-256 `a52aa97602b8893b8aafd97fa542712b403e5091dcc529774c913f67b8ecbf31`. The subsequent ordinary iPhoneOS Release archive passed `python3 -B scripts/check_mir_lab_assets.py --expect normal <archive>/Products/Applications/Bmaps.app` in the same checkout. Follow the [comparison instructions](9_MAP_ENGINE.md#mir-lab-offline-comparison) for verification and rollback.

**TestFlight delivery.** After owner acceptance on Honor, 1.13 (116) was archived from `04dfd4c` with the same four comparison properties. The only change from `1dcacb1` was the iOS build number. The archive passed `python3 -B scripts/check_mir_lab_archive.py /private/tmp/bmaps51/accepted116.xcarchive --build 116`. The exported IPA passed signature, identity, arm64 UUID, privacy manifest and asset checks. Local SHA-256 for `build/mir-lab/Bmaps-1.13-116.ipa` was `7d328379eee7ca2e087c972a6ff15e23d7b4ebc709878ecfc7d08b319e462986`. App Store Connect accepted 40,694,827 bytes and reported `VALID`. After the owner-authorized `usesNonExemptEncryption=false` declaration for 116, TestFlight reported `READY_FOR_BETA_TESTING` for internal testing. A build-specific lookup confirmed the existing internal group has access. External status was `READY_FOR_BETA_SUBMISSION`. No external review, public submission, invitations or group changes were made. Build 115 was left at `MISSING_EXPORT_COMPLIANCE` and lacks the combined scene, larger touch targets and gallery. Keep both laboratory builds out of public App Store submissions. This completes M56v delivery. Installation on a physical iOS device and M56 renderer parity remain unverified.

**Local acceptance checks.** The same focused commands passed 72 viewer and 108 engine tests. The replacement `build/mir-lab/Bmaps-Mir-Lab.apk` passed the APK and asset checks, SHA-256 `797f54d0ed1e5354bda20ea915d2702bb6f1019e894b5f6a342aee6c7dd6f906`. Honor retained both downloaded maps. On the bundled map, a swipe advanced the open gallery from the first to the second image without moving the map. The iPhone 17 Pro simulator also advanced to the third image by button, dismissed the card and exercised split and pinch. These gallery checks preceded the final cluster correction. After zooming on Honor, both panes listed exactly IDs 198 and 663 for the two-member badge that previously opened a four-member list.

The [comparison build](9_MAP_ENGINE.md#mir-renderer) keeps MapComposeMP as the ordinary Bmaps renderer. M45–M53 introduce logical coordinates, bounded tile sessions, the optional Mir adapter and geometry-only review. The M54 table separates host coverage from the visual comparison still needed in Bmaps. Repeat the same inputs with each adapter. Android requires the tablet and iOS uses the simulator.

| Scenario | Host evidence | Compare on both platforms | Android | iOS simulator |
| --- | --- | --- | --- | --- |
| Online constructor | Tile identity, visibility, alpha and cancelled reads | Change source while panning and compare order and holes | Pending | Pending |
| Offline package | Sparse levels, bounds and generation replacement | Open a sparse package and switch layers during zoom | Pending | Pending |
| Camera | Resize, stale sessions and command results | Rotate, leave and return to the same viewport | Pending | Pending |
| Package-free review | Geometry with no source and selected pin projection | Scrub a long track and compare cursor and endpoints | Pending | Pending |
| Route editing | Stroke and hit tests | Drag vertices and check undo, taps and selection | Pending | Pending |
| Clustering | Membership and large logical coordinates | Zoom through expansion and across the date line | Pending | Pending |
| Callouts | Marker selection and camera projection | Tap overlapping markers and use callout actions during motion | Pending | Pending |
| Navigation | Camera destination constraints | Follow, interrupt, recenter and switch screens mid-read | Pending | Pending |

Focused Android host runs passed 114 map-engine tests in the default build and 122 in the comparison build, plus 37 viewer and three constructor tests in the default build. Host tests cover failed-session suppression, delayed callbacks, replacement and healthy resize. Source checks cover wiring on both platforms. Alternating two overlapping views 100 times required 13 uploads for 12 tiles and a pin. Resizing retained the images, and simulated resource loss forced two new uploads. Lifecycle behavior on a failed native view still needs device verification. The experimental Android debug APK assembled and its four ABI libraries contained the five Mir JNI entry names. The map-engine tests compiled for the iOS arm64 simulator. The APK checker also verifies required DEX definitions.

Both debug adapters ran in Bmaps on Honor and the iPhone 17 Pro simulator (iOS 26.0). On Android, launch with `--ez fixture-map true`, add a map, choose Build a map, open it, swipe, background and return, then go back and reopen. On iOS use `--preview-map` and Open map. At rest the centered square including controls matched within three values per RGB channel at all 3,686,400 Android pixels and 1,454,436 simulator pixels. This synthetic comparison does not establish motion parity. A simulator drag showed no displacement on one fixture run. With `--online-map` both simulator adapters displayed OpenStreetMap through zoom, drag and resume. Label density differed at low zoom. Honor displayed real tiles with Mir using `--ez fixture-map false`. Source switching and the remaining M54 scenarios are open.

On Honor, Android UiAutomation injected two simultaneous touch pointers into the real online map. At (960,1500), expand the radius from 155 to 620 px over 1280 ms, then 160 to 640 over 240 ms. Contract in reverse order over 400 and 720 ms. Repeat, then expand from 160 to 480 at (670,1160) over 1120 ms and contract over 960 ms. A host test separately checks the focal point through 70 updates. On the iPhone simulator XCTest performed three expansions (2×, 2×, 1.6×), a 0.5× contraction, drag and resume.

Rapid reversal exposed the background, then a world-scale overview looked nearly uniform after the location jump. Before and after limiting overview magnification, decode the 768×1200 Honor recordings at 96×150, omit the top and bottom ten rows and count pixels with all RGB channels below 45 or within three units of (240,237,231). The fraction exceeded 10% in 22 of 417 frames before and zero of 413 after. Peaks were 68.5% and 5.16%. This scene-specific screening can count map colors. It cannot certify frame pacing, finger drift or general coverage. Enlarged raster labels remain visible during rapid zoom until detail arrives. No location captures are checked in.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export PATH="$HOME/Library/Android/sdk/cmake/3.22.1/bin:$PATH"
flags="-Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true"
opts="--offline --console=plain --no-configuration-cache --max-workers=3"
./gradlew $flags :core:map-engine:compileTestKotlinIosSimulatorArm64 :androidApp:assembleDebug --continue $opts
tests="MirRendererTest MirSlotCacheTest MirSessionBridgeTest MirGeometryTest MirInteractionTest MirTileFramesTest TileSessionTest TilePyramidTest WorldTileWindowTest CoordinatesTest CameraControllerTest OverlayRegistryTest"
set --
for test in $tests; do set -- "$@" --tests "*$test*"; done
./gradlew :core:map-engine:testAndroidHostTest "$@" $opts
./gradlew $flags :core:map-engine:testAndroidHostTest "$@" --tests '*AndroidMirRendererTest*' $opts
./gradlew :feature:constructor:testAndroidHostTest --tests '*OnlineMapViewModelTest*' $opts
./gradlew :feature:viewer:testAndroidHostTest --tests '*OfflinePyramidTest*' --tests '*ViewerViewModelTest*' --tests '*AnnotationClustererTest*' $opts
```

An intermediate Mir debug APK before page refinement ran 100 back/reopen cycles on Honor at 1920×3000. Wait 0.8 s after Back and 1 s after Open map. Check SurfaceView removal and reattachment, background and resume every tenth cycle, then sample `adb shell dumpsys meminfo bes.max.bmaps`. One process survived and all eleven centered fixture samples matched. Whole-process graphics memory ranged from 151,304 to 152,080 KiB at cycles 10–100. PSS rose from 335,090 to 349,250 KiB over those samples. This 14,160 KiB difference requires investigation. It does not establish compliance with retained memory or GPU budgets.

M55 ran 100 bgfx Noop lifecycles in Debug and Release. Each cycle reopened at five textures, two vertex buffers, two index buffers and zero framebuffers. Eight single-pixel uploads raised the texture count to 13. Three simultaneous diagnostic surfaces used two extra framebuffers. Raster submission during concurrent ownership returned unsupported as expected. The replay rejected stale generations, resized both surface types, removed secondary surfaces and recovered raster content by uploading again. All four focused tests passed in both configurations. Resource counts do not measure retained bytes, OS suspension, crash recovery or presentation. The native resize replay does not verify that Bmaps preserves the native owner through IME or split-screen changes.

```sh
for b in "$debug" "$release"; do
    cmake --build "$b" --target mir_bgfx_raster_test mir_bgfx_coordinator_test mir_bgfx_revision_patch_test mir_bgfx_exclusion_test --parallel 4
    ctest --test-dir "$b" --output-on-failure -R '^mir_bgfx_(raster|coordinator|revision_patch|exclusion)_test$'
done
```

M56 bgfx reference `d9600d6b14925d99119b20cbdece948405895318`.

**Open on 2026-12-17.** Claude Opus and Gemini Neon High reviewed M48, M53 and M56 sequentially at each checkpoint. The Opus CLI used its model alias. The [lock](../mir/deps/bgfx.lock.json) and M55 replay at `d4d7100` define the comparison baseline. The [frozen M05 workload](../mir/verification/budgets-v1.json) remains unchanged. The selection checker verifies thresholds only. Approval to continue past M28 and M40 did not grant an M56 exception. No exceptions or final parity sign-off have been granted. Keep bgfx selectable and defer the direct implementation gate.

| Evidence and reproducer | Impact | Required comparison and direct-backend check |
| --- | --- | --- |
| [Combined motion](../mir/GRAPHICS.md#motion-and-presentation) on Honor and simulator, with the GPU marker and live Compose overlay | Live overlay drift exceeded M05. GLES joins are partial. Vulkan and simulator Metal lack verified display identity. | Match displayed frames to camera revisions. Measure all four motions, p95 drift ≤2 px and maximum ≤5 px. Verify a single visible and tappable owner during handoff. |
| [Dense replay](../mir/GRAPHICS.md#native-dense-replay) and [raster replay](#mir-raster-evidence) with delayed tiles and layer replacement | Short runs and CPU timings cannot establish presented pacing, input latency, image parity or sustained upload rate. | Repeat cold and warm runs at each supported rate with matching scenes. Check the M05 timing, reference pixels, seams and upload limits including navigation, picking and live geometry updates. |
| Attempt a raster frame with three surfaces in the M55 test, then open a second Bmaps screen while the first is attached | The single-target raster API rejects concurrent targets. An overlapping host waits for release and can stay blank while the first remains attached. | Verify independent content and correct picking on simultaneous surfaces across resize, release and recovery. |
| Replay M55 on real backends, background and resume during upload, exercise [restart scenarios](../mir/GRAPHICS.md#graphics-acceptance) and compare the M54 matrix | Host counts leave memory, idle energy, actual presentation, fallback and restart behavior open. The matched Bmaps release comparison is blocked. The comparison flags disable Android release and the Shared release framework. Separate Gradle dry runs confirmed both release tasks are absent. Debug APK contents cannot establish release growth. | Use an isolated non-distributable release-equivalent measurement build for the 5 MiB compressed growth limit per ABI. Check retained growth after 100 cycles, peaks, idle submissions, energy, recovery time, retry count, and stale frames against M05. Record missing physical iOS metrics separately. |

Do not attribute gaps in the Kotlin adapter or unavailable measurements to bgfx. Record the owner's disposition for each demonstrated limitation before advancing.

```sh
# Each dry run must fail at task selection for the first requested release target.
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true :androidApp:assembleRelease :shared:linkReleaseFrameworkIosArm64 --dry-run --offline --console=plain --no-configuration-cache --max-workers=3
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true :shared:linkReleaseFrameworkIosArm64 --dry-run --offline --console=plain --no-configuration-cache --max-workers=3
python3 -B -m unittest discover -s scripts -p 'test_mir_surface_session.py'
python3 -B -m unittest discover -s scripts -p 'test_mir_budgets.py'
python3 -B mir/verification/check_budgets.py
```

### Mir marker evidence

M41a adds [native symbol batches](../mir/README.md#native-symbol-batches). The focused test compares 400 seeded batches to full rebuilds, checks rejected batches and changes one record in a 10,000-symbol store. This tests CPU state only.

M41a.1 recorded [presentation capabilities](../mir/GRAPHICS.md#frame-identity-and-confirmation) using the GPU marker path and Combined motion on 2026-12-16. In one short Honor SurfaceView capture the trace joined 282 of 285 GLES submissions to individual EGL display records. Three were unconfirmed when logging ended. All 284 Vulkan submissions reported unsupported confirmation. Both simulator Metal modes reported unsupported confirmation at revision 120. These counts describe the probe, not display loss rates. Host tests exercised resize, stale tickets, missing EGL timestamps and mismatched joins. The owner approved strict selection by default and explicit approximate selection for ordinary Bmaps interactions.

M41b implements [animated symbol frames](../mir/README.md#animated-symbol-frames) in native C++. Three focused host tests passed in Debug and Release. They exercise interrupted movement, large coordinates, overlapping markers, quarter turns, delayed and missing confirmations, dropped submissions, eviction and surface replacement. The motion and frame tests also passed with undefined behavior checks. Mobile rendering and input routing still use their existing paths. The M41a.1 measurements concern the probe only.

M41c adds [bounded marker images](../mir/README.md#marker-image-residency). A host backend tests late callbacks, identical image reuse, quota deferral, pressure and delayed completion across generations. Its simulated fences do not demonstrate mobile GPU completion.

M41d [clip probe](../mir/GRAPHICS.md#marker-image-clipping) captured [Honor Vulkan](../benchmarks/mir/graphics/clips-vulkan.png), [Honor GLES](../benchmarks/mir/graphics/clips-gles.png) and [simulator Metal](../benchmarks/mir/graphics/clips-metal.png). Each capture matched 36,496 interior and exterior probes for square and circular crop and fit, excluding the boundary band. No magenta atlas bleed was detected. Host checks covered animated radii, inverse hit geometry, fallback to lower symbols and three texture runs for 10,000 quads on bgfx Noop. The six updated shader payloads matched the host variants in all four Android ABIs and the simulator executable. These are sample paths only.

M41e [photo stacks](../mir/README.md#photo-stacks) passed Debug and Release checks for reversal, selection, placeholder replacement and bounded layout with 100,000 source photos.

M41f [declarative artwork](../mir/README.md#declarative-artwork) passed five recorder tests and two Skiko Compose scene tests. Across 120 pose-only frames the upload callback received no extra pixels. Mobile GPU upload from this callback remains unverified.

M41g [interaction handoff](../mir/README.md#interaction-handoff) passed eight JVM ownership, input and scene tests plus the Marker Lab handoff test. Honor displayed a fixed panel, toggled Save and retained the change after movement. This Compose fixture simulates the preview. Native GPU to Compose synchronization, accessibility services and every intermediate mobile frame remain unverified.

M41h [dense replay](../mir/GRAPHICS.md#native-dense-replay) submitted 10,000 animated markers in both scenes. These short Pan runs measure elapsed native time through submission, including any blocking, after uploads and placeholders stopped. Values are median / p95 milliseconds with sample count. The Android comparison used the same debug app with a temporary CMake C++ flag `-O2` for arm64. The measured dense renderer is from 77a61dd. Optimized rows use a debug APK with native optimization, without release signing.

| Backend | Shared | Unique |
| --- | --- | --- |
| Honor GLES debug | 27.50 / 58.79 (103) | 25.19 / 41.88 (77) |
| Honor Vulkan debug | 33.86 / 57.95 (93) | 31.11 / 44.80 (51) |
| Honor GLES optimized | 8.04 / 10.62 (414) | 8.42 / 10.80 (400) |
| Honor Vulkan optimized | 9.77 / 16.00 (365) | 10.67 / 16.58 (351) |
| Simulator Metal | 3.98 / 4.82 (166) | 3.57 / 6.07 (197) |

Shared and unique runs uploaded 2 and 51 textures including the placeholder, retaining 260 and 2,560,004 bytes of texture payload. Peak reported decoded payloads were 256 and 102,400 bytes. Warm frames used 1 and 50 ordered batches without reuploads. On four optimized Honor paused captures the isolated circle centroid differed from the final logged anchor by under 0.06 px. Physical drift during motion, presentation latency and total memory remain open. Before reusing bindings the unique optimized medians were 18.59 ms on GLES and 22.61 ms on Vulkan. These short runs do not establish sustained frame pacing.

M42 Track blocks captures on [Honor Vulkan](../mir/verification/geometry/track-vulkan.png), [Honor GLES](../mir/verification/geometry/track-gles.png) and [simulated Metal](../mir/verification/geometry/track-metal.png). Debug and Release host tests verified sealed block identity and emitted 1,999,998 triangles for a fully visible straight million-point track. The mobile sample renders a moving window over a segmented million-point path. Full-track mobile throughput and frame pacing are unmeasured.

M43 Clipped polygons captures on [Honor Vulkan](../mir/verification/geometry/polygon-vulkan.png), [Honor GLES](../mir/verification/geometry/polygon-gles.png) and [simulated Metal](../mir/verification/geometry/polygon-metal.png). Debug and Release host tests checked nested holes, clip edges, translucent overlap, stroke order and reverse picking. The sample validates seven landmarks before submission. Captures are visual references. Pixel-level boundary tolerances remain open.

M44 [local publication](../mir/README.md#local-publication) passed both offline smoke commands with JDK 21 and Gradle 9.3.1. Independent consumers ran JVM checks, verified Android native packaging and linked iOS simulator and device executables. Only the simulator was used for iOS runtime checks. The graphics samples still build from source. MapComposeMP remained the Bmaps default.

Focused checks passed with the Android SDK CMake tools on PATH and JDK 21.

```sh
for config in Debug Release; do
    b="/tmp/mir-symbols-$config"
    cmake -S mir -B "$b" -G Ninja -DCMAKE_BUILD_TYPE="$config"
    cmake --build "$b" --target mir_symbols_test mir_symbol_motion_test mir_symbol_frame_test mir_marker_images_test mir_marker_clip_test mir_photo_stack_test mir_dense_sample_test mir_track_blocks_test mir_track_sample_test mir_polygon_test mir_polygon_sample_test mir_marker_sample_test mir_tile_transition_test
    ctest --test-dir "$b" --no-tests=error --output-on-failure -R '^mir_(symbols|symbol_motion|symbol_frame|marker_images|marker_clip|photo_stack|dense_sample|track_blocks|track_sample|polygon|polygon_sample|marker_sample|tile_transition)_test$'
done
python3 -B -m unittest discover -s mir/verification -p 'test_trace_motion.py'
sh mir/android-sample/src/hostTest/m27/test.sh
sh mir/verification/metal-motion.sh
```

### Mir raster evidence

Mir Stage 4, M29–M40, 2026-12-16. The [raster pipeline](../mir/README.md#raster-pipeline) has focused host coverage. The exported fixture replay verified delayed completion, cancellation during a gesture, sparse fallback under pressure, ordering and opacity. Separate tests exercised interrupted replacement, fractional sampling and camera limits. The Android and Metal motion host checks passed. The standalone Android debug sample and simulator framework linked. The simulator linker warned about an ICU object targeting 18.5 with a minimum target of 16.0.

The sample rendered 14 fixed textures on Honor ROD2-W09 and the iPhone 17 Pro simulator. Retained Pan frames cover [Vulkan](../benchmarks/mir/graphics/raster-vulkan.png), [GLES](../benchmarks/mir/graphics/raster-gles.png) and [simulated Metal](../benchmarks/mir/graphics/raster-metal.png). Twelve interior samples per Pan capture across six Android and two simulator frames differed from the reference by at most one channel unit using approximate Display P3 conversion on Honor. Combined motion also produced images on all three paths. These spot checks leave rotated seam counts and full-frame tolerances open.

Short GLES SurfaceView runs measured synthetic callback to EGL display time. Pan had 312 observations with p95 32.01 ms and p99 32.04 ms. Combined had 331 with p95 31.98 ms and p99 32.06 ms. After the resize and fallback fixes the repeated GLES run measured p95/p99 of 31.80/32.04 ms for Pan (308) and 32.02/32.07 ms for Combined (309). Consecutive EGL IDs had p99 display intervals of 16.63 ms in both runs. Two intervals per run exceeded 16.67 ms, with maxima of 33.26 and 24.95 ms respectively. The 96 color checks repeated within one channel unit. These captures precede the final stale-owner and inset fixes. The runs used prepared tiles. The owner limited iOS verification to simulators. Device latency and driver behavior on iOS remain unknown. The owner accepted M40 for entry to M41a. Streaming under load and matched M05 measurements remain open for M56. Vulkan presentation capability is assessed at M41a.1. The [simulator comparison](../mir/GRAPHICS.md#raster-transition-comparison) shows a double glyph at 24 ms with adaptive label replacement. The owner approved instant labels, adaptive photos and immediate replacement when overlap exceeds the budget. The focused transition test covers these defaults. MapComposeMP remained the Bmaps default.

Claude Opus and Gemini Neon High reviewed M35 and M40 in sequence. The CLI selected Opus by alias. The supplemental transition board was added after the M40 diff was sent. The final focused native runs passed 16 tests in each of Debug and Release. Four coordinator and graphics tests passed in both configurations. Use the [exported fixtures](../mir/README.md#raster-comparison-fixtures) and run from the repository root.

```sh
set -- raster_sample raster_gate tile_transition tile_border raster tile_fallback tile_cache tile_decode tile_plan tile_requests tile_prefetch camera_motion frame_scheduler transition_board cartography geographic_lookup
for config in Debug Release; do
    b="/tmp/mir-raster-$config"
    cmake -S mir -B "$b" -G Ninja -DCMAKE_BUILD_TYPE="$config" -DMIR_REQUIRE_RASTER_GATE=ON -DMIR_FIXTURES=/tmp/mir-raster-fixtures
    cmake --build "$b" --parallel 4 --target $(for t in "$@"; do echo "mir_${t}_test"; done)
    ctest --test-dir "$b" --no-tests=error --output-on-failure -R "^mir_($(echo "$*" | tr ' ' '|'))_test$"
done
sh mir/android-sample/src/hostTest/m27/test.sh
sh mir/verification/metal-motion.sh
```

### Earlier Mir evidence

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
