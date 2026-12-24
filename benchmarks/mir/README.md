# MapComposeMP baseline for Mir

## Scope and evidence

The [API 36 report](mapcompose-api36/report.json) records one diagnostic run on a read-only Pixel 9 Pro emulator. The Android host used the existing debug constructor fixture and MapComposeMP 1.1.3. It does not consume Mir's synthetic M02 layers. [Metadata](mapcompose-api36/metadata.json) identifies the app source and test configuration. The APK contains the whole debug app for one ABI. Its size cannot establish a release size delta.

The [layer trace](mapcompose-api36/latency.txt) contains the refresh period and raw SurfaceFlinger samples. The [v1 capture](mapcompose-api36/capture.tsv) retains presentation timestamps in order. Intervals use nearest-rank percentiles. The [PSS line](mapcompose-api36/meminfo.txt) describes the process after the gesture. The [screenshot](mapcompose-api36/fixture.png) shows the settled fixture, not a simultaneous timing observation.

**Physical baseline pending.** Keep measured acceptance comparisons blocked. This diagnostic cannot attribute a presentation to an input or submission. The fixture has no tracked marker. No physical power, thermal, GPU memory or matched release-size evidence is available. Preserve unavailable measurements as null. Obtain owner-supplied physical Android and iOS traces, marker and reference captures, matched release artifacts and power readings under the frozen workloads before comparing supported scenarios. For Android API 29, rotation and Mir-only scenes without a matching Bmaps host, use standalone fixture acceptance. Bmaps requires API 30 and its map adapter disables rotation.

## Reproduction

The following focused instrumentation command produced the debug APK. On API 36 Espresso failed during input injection with `NoSuchMethodException: android.hardware.input.InputManager.getInstance`. The ADB run below was separate. The instrumentation test remains failed.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ANDROID_SERIAL=emulator-5576 ./gradlew :androidApp:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=bes.max.bmaps.RasterMapDeviceTest -Pandroid.injected.build.abi=arm64-v8a --max-workers=3 --console=plain
```

On an isolated emulator, install the resulting APK with `adb install -r -t`. Start `adb shell am start -W -n bes.max.bmaps/.MainActivity --ez fixture-map true`. Choose **Add map → Build a map → Open map** and wait for tiles. At 1280 × 2856 and 480 dpi tap **Zoom in** twice. Warm up with horizontal swipes from 960 to 320 and back at y=1350, 640 ms each. Use `adb shell dumpsys SurfaceFlinger --list` to identify the current activity layer. The numeric layer suffix changes on each launch.

The historical run hashed the local test APK used for installation. It did not independently verify the installed bytes. Its window used `/proc/uptime` at 10 ms resolution. The post-run memory dump showed equal Uptime and Realtime readings of 1225466 ms. Treat the bounds as approximate. A preliminary run retained stale timestamps despite clearing the layer.

For new runs record the following in one device shell, substituting the current layer. Confirm the layer uses the same [monotonic clock](https://developer.android.com/reference/android/os/SystemClock) as Android uptime. Use the Uptime values in milliseconds, excluding suspend time. Save `window_start_ns` as start × 1,000,000 and `window_end_ns` as (end + 1) × 1,000,000 − 1. Record the source, resolution and alignment in metadata. Retain only the layer dump as latency.txt.

```sh
dumpsys SurfaceFlinger --latency-clear "$layer"
dumpsys meminfo bes.max.bmaps | grep 'Uptime:'
input swipe 990 1350 290 1350 1400
sleep 0.6
dumpsys meminfo bes.max.bmaps | grep 'Uptime:'
dumpsys SurfaceFlinger --latency "$layer"
```

The layer history is bounded. An empty interval set or possible buffer saturation requires another capture. Even without a warning, verify duration independently. For the 60-second physical workload collect complete traces with [Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline) where available or equivalent presentation instrumentation. A short layer dump cannot validate that workload.

Save the TOTAL PSS summary from `adb shell dumpsys meminfo bes.max.bmaps` and the PNG from `adb exec-out screencap -p`. From the repository root, set `run` to a new capture directory containing these inputs. Immediately run `adb shell pm path bes.max.bmaps`. For a single APK, copy the returned path without the `package:` prefix into `installed`. Record the device-side digest from `adb shell sha256sum "$installed"` as `installed_apk_sha256` in metadata. For split packages retain each APK and hash separately and skip this single-APK comparison.

```sh
adb pull "$installed" "$run/installed.apk"
python3 -B scripts/mir_baseline.py --metadata "$run/metadata.json" --scenario fixture-pan --latency "$run/latency.txt" --meminfo "$run/meminfo.txt" --screenshot "$run/fixture.png" --apk "$run/installed.apk" --output-dir "$run"
```

Run `python3 -B -m unittest discover -s scripts -p 'test_mir_baseline.py'` to verify filtering, capture encoding, percentile calculations and unavailable evidence handling.

## Stage 6.2 large scenes

Run `./gradlew -Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true -Pmir.lab=true :core:map-engine:testAndroidHostTest --tests '*MirLargeSceneTest' --info`. The host replay uses 100,000 visible records or 1,000 pre-grouped representatives of 100 each. Grouping cost is excluded. It moves the center, changes scale and rotates by 28 degrees. After three warm-up passes it samples five passes of four poses. The fake submission counts texture uploads and hashes packed coordinates and slots. It does not time the GPU.

On the M61h sources (270f94c) the warmed JVM medians in milliseconds were 3.199 for marker queries, 0.740 for geometry and 0.309 for staging and packing. The grouped replay measured 0.179, 0.039 and 0.016 respectively. Both uploaded one texture on the first frame and none thereafter. The dense replay submitted 10,000 quads and omitted 90,000. The grouped replay submitted 1,000 and omitted none. Digests were 1593375697 and 65113745.

For the physical run use an arm64 optimized Mir Lab build on Honor ROD2-W09, Blue Marble, Hybrid, Dense points, 100,000, animation off. Repeat with clustering enabled after resetting the camera. Warm with one horizontal swipe pair, wait two seconds, sample idle for two seconds and collect three pairs using the [SurfaceFlinger protocol](../../mir/verification/compare_vulkan.py). Pool intervals within each swipe. The panel ran at 60 Hz. GPU service statistics identified bgfx on Vulkan. The shared Lab camera does not rotate. Test rotation separately with the host replay and ordinary viewer.

The 6.1 dense warm-up screenshot reported 29,008 visible, 9,991 admitted, zero grouped and 19,017 omitted. The clustered view has a 160-symbol limit and reported zero omitted groups. These counts describe the screenshot only. Movement changes the viewport and raster budget.

### M61l comparison

The [Honor intervals](graphics/honor-large-scenes.json) use the same release configuration and 60 Hz app mode for both builds. Values below are pooled within-swipe intervals in milliseconds. Each row covers three pairs of 540 ms swipes. The repeat starts from a fresh install over existing data with clustering enabled immediately after selecting the dense scene. First-run PSS was 368,539 versus 335,886 KiB for dense points and 419,585 versus 391,217 KiB for clusters. The clustered repeat measured 343,721 versus 350,831 KiB. These process snapshots include caches and runtime state.

| Workload | 6.1 median | 6.2 median | 6.1 p95 | 6.2 p95 | 6.1 max | 6.2 max |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Dense | 83.16 | 83.16 | 99.79 | 83.16 | 149.68 | 182.94 |
| Clustered | 16.63 | 16.63 | 16.63 | 33.26 | 33.26 | 49.89 |
| Clustered repeat | 16.63 | 16.63 | 33.26 | 33.26 | 33.26 | 33.26 |

Both versions presented zero new map frames during each two-second idle window and resumed on input. Replaying a two-pointer pinch at (960, 1500) from radius 155 to 550 px over 850 ms and back gave median intervals of 33.26/49.89 ms versus 33.26/33.26 ms for dense points. Clustered pinch medians were 16.63 ms in both directions on both builds. The worst clustered zoom-out interval increased from 49.89 to 66.52 ms. The shared camera applies zoom and pan only. The device advertises 90 and 120 Hz, but the measured surface stayed at 60 Hz. No system display settings were changed. These SurfaceFlinger samples cannot establish input-to-present latency or frame-synchronized Compose drift. Those remain separate M56 checks.

After resetting the camera, the dense views admitted exactly 9,975 of 28,963 visible anchors and omitted 18,988. Clustering represented the visible set with zero reported omissions. Comparing RGB over x in [0,1920) and y in [660,2750) found zero differences in 4,012,800 pixels per scene, dense and clustered. This checks settled pixels only. Free-running swipes can end at slightly different centers.

A longer isolated replay repeated the same four poses 80 times and discarded 30 warm-up passes. Dense query, geometry and staging/packing medians changed from 3.026/0.274/0.132 ms to 1.911/0.246/0.125 ms. With pre-grouped representatives the medians changed from 0.052/0.028/0.014 ms to 0.084/0.033/0.014 ms. The 320-frame packed digests matched for both workloads. The short and extended runs are sensitive to JVM warm-up. No consistent device frame-rate gain was established.

At a steady 10,000 quads, the Android bridge still sends 400,000 bytes per submission in two arrays. The native surface reuses index, position and quad storage. A separate 300-submission JVM packing probe measured approximately 401,424 versus 1,402 allocated bytes per frame at constant draw count. Changing counts can still resize the arrays. The Metal adapter borrows vertices and uses one reusable buffer. The same image still uses a single adjacent bgfx batch. Instancing was deferred because it would require a separate shader path and the current data do not isolate vertex transfer as the limiting cost. The next measurement should isolate fragment cost from overlapping artwork at equal admissions.

### Stage 6.4 migration check

Local signed arm64 APKs used the same ABI. The archived Stage 6.3 Lab APK was 15,977,669 bytes. The first Mir-only Lab candidate was 15,874,259 bytes and the standard candidate without Lab media was 12,260,270 bytes. These figures describe APKs before final review fixes. The standard candidate opened the existing 248.7 MB offline map on Honor ROD2-W09. The reviewed Lab APK was 15,877,099 bytes. On Honor ROD2-W09 the same two-pointer zoom trace with 1,000 objects, Hybrid and clustering yielded 65 and 59 frames. Median intervals were 16.63 ms both ways. P95 was 16.63 ms in and 33.26 ms out, matching the earlier rounded values. With photo 2 of 4 open, process PSS was 332,390 KiB versus 319,304 KiB before migration. RSS was 504,116 versus 492,320 KiB. The new session also exercised split view. One sample per build cannot attribute memory growth to a particular change or establish sustained performance.

### Stage 6.5 verification

Both native moves passed 42 tests with `ctest --test-dir /private/tmp/s64/host --no-tests=error --output-on-failure` in the local fixture and JNI build. The host library exports matched the 41 C and JNI names from the earlier host build. This comparison excludes Android-only symbols.

From the repository root, the focused checks below passed with JDK 21, the Android SDK CMake and Ninja on PATH and the local JVM Skia dependency setup. The temporary Gradle init scripts belong to this workstation. The final JVM run covered 94 core and 15 Compose tests. The iOS tasks below compile simulator code and link standalone consumers without launching an iOS device.

```sh
./gradlew -I /private/tmp/s64/fresh.gradle --no-configuration-cache --offline --console=plain --max-workers=3 --continue -p mir -Pmir.mobile=true -Pmir.samples=true -I /private/tmp/s64/skiko.gradle :mir-compose:jvmTest --no-daemon :mir-core:jvmTest :mir-compose:compileKotlinIosSimulatorArm64 :mir-compose:compileAndroidMain
./gradlew --no-daemon -p mir --console=plain --no-configuration-cache --max-workers=2 -Pmir.dokka=true -Pmir.mobile=true -Pmir.renderer=true -I "$PWD/scripts/check_mir_dokka.gradle" :verifyMirDokka
GRADLE="$PWD/gradlew" sh mir/verification/publication-smoke.sh portable
GRADLE=/private/tmp/s64/gradle-publication sh mir/verification/publication-smoke.sh mobile
python3 -B scripts/check_mir_kdoc.py
python3 -B -m unittest discover -s scripts -p 'test_check_mir_kdoc.py'
python3 -B -m unittest discover -s scripts -p 'test_mir_native_docs.py'
python3 -B -m unittest discover -s scripts -p 'test_check_docs.py'
python3 -B scripts/check_docs.py
python3 -B scripts/license_headers.py
```

The mobile wrapper starts Gradle with `--no-daemon --max-workers=3`. Reusing an existing daemon had failed to locate CMake. The documentation checks also validated 113 guide links and eight Kotlin snippets against three executable cookbook files during development.

## Stage 7.2.1 offline vector replay

[Scene definitions](vector/scenes.json) freeze four workloads and the original gesture injector. [Historical captures](vector/historical-captures.json) preserve the two supplied Stage 7.1 inputs byte for byte as arrays of lines, including line endings. [Historical results](vector/historical-results.json) retain each gesture window, accepted timestamps, pooled timing and SHA-256 fingerprints of the original files.

### Indexed tile preparation

The [host probe](../../scripts/mir_vector_probe.py) compares CPU raster availability and indexed packing on the same saved PBF inputs. Use an existing host JNI library and local, unmodified tiles. The [recorded inputs and results](vector/indexed-probe.json) list SHA-256 fingerprints in argument order. The source tiles are external.

```sh
python3 -B scripts/mir_vector_probe.py /private/tmp/mir7-jni/libmir.dylib /private/tmp/ofm0.pbf /private/tmp/ofm5.pbf /private/tmp/ofm9.pbf /private/tmp/ofm12.pbf /private/tmp/ofm14.pbf
```

The fixed daytime paint order is identical at all source levels. Each input generates 1 + 4 + 16 + 64 requests across all children at scales 1, 2, 4 and 8. The probe repeats each request and checks return codes and packed lengths. The output buffer is 1 MiB per request. Counts below include each request once.

| Worker revision | CPU success | Packed | Fallback | Total packed bytes |
| --- | ---: | ---: | ---: | ---: |
| 8d9f525f | 425 | 233 | 192 | 45,112,522 |
| 96b25722 | 425 | 419 | 6 | 33,245,122 |

Four of five whole tiles and two of twenty 2× children still need CPU fallback. The sample heavily weights small children. These totals describe geometry preparation only. They cannot establish GPU residency, rendered pixel parity, upload volume or frame pacing. Use the matched release protocol below before promoting indexed rendering.

### Focused verification for Stage 7.2

The following checks used existing host test directories and JDK 21. Replace the three local build directories with the corresponding JNI, sanitizer and bgfx Debug trees. The Android Gradle tasks run on the host. The last Lab run logged an incremental Kotlin compiler failure for `RasterTileFormat` during the profile switch and completed successfully. The reports contained 31 JVM cases, 21 ordinary-profile cases and 72 Lab cases. The two profiles share six cases.

```sh
cmake --build /private/tmp/mir7-jni --target mir_core -j 4
./gradlew --offline -p mir -Pmir.jniHostDir=/private/tmp/mir7-jni :mir-core:jvmTest --rerun --tests '*VectorMeshTest' --tests '*VectorFeaturesTest' --tests '*VectorPresentationTest' --tests '*VectorNameTest' --tests '*PoiIconPagesTest' --tests '*VectorStyleTest' :mir-compose:jvmTest --tests '*CurvedVectorNameTest'
./gradlew --offline -Pmir.lab=false :feature:viewer:testAndroidHostTest --tests '*OfflinePyramidTest' :core:map-engine:testAndroidHostTest --tests '*VectorLabStateTest'
./gradlew --offline -Pmir.lab=true :core:map-engine:testAndroidHostTest --tests '*VectorLabStateTest' --tests '*MapVectorPoiTest' --tests '*MapVectorNameTest' --tests '*MirSessionBridgeTest' --tests '*MirGeometryTest' :feature:viewer:testAndroidHostTest --tests '*VectorLabDisplayTest' :feature:constructor:testAndroidHostTest --tests '*OnlineMapViewModelTest.vectorEconomyChangesWithoutReopeningTheSource'
cmake --build /private/tmp/mir72-sanitize -j 4 --target mir_indexed_tile_test mir_vector_api_test mir_geometry_tile_test mir_polygon_test mir_polygon_sample_test mir_mvt_mesh_test mir_geometry_cache_test mir_contours_test
ctest --test-dir /private/tmp/mir72-sanitize -R '^mir_(indexed_tile|vector_api|geometry_tile|polygon|polygon_sample|mvt_mesh|geometry_cache|contours)_test$' --output-on-failure
cmake --build /private/tmp/s62/probe-Debug --target mir_bgfx_roads_test mir_bgfx_geometry_test mir_bgfx_raster_test mir_bgfx_coordinator_test mir_bgfx_revision_patch_test -j 4
ctest --test-dir /private/tmp/s62/probe-Debug -R '^mir_bgfx_(roads|geometry|raster|coordinator|revision_patch)_test$' --output-on-failure
python3 -B -m unittest discover -s scripts -p 'test_mir_vector*.py'
python3 -B -m unittest discover -s feature/viewer/src/mirLabTest/python -p 'test_vector_lab_controls.py'
```

All eight sanitizer checks, five bgfx Noop cases and 17 Python checks passed. See the [device results](#honor-rollout-comparison) and [simulator comparison](#offline-fixture-and-simulator-comparison).

### Historical Stage 7.1 evidence

Honor ROD2-W09 ran the isolated, debug-signed arm64 release on source revision `cf8bb3392e69273be8e9f9468d385ac2718c1cac`, before the offline edge fix `6c86443740708b06245d1268f93715f0e39a3101`. The saved OpenFreeMap area covered source levels 9–14. High detail ran first. The exact package contents, initial camera, cache state and APK digest were unavailable. The historical area cannot be identified with any of the four fixed scenes. These samples are ineligible for matched Stage 7.2 comparisons.

| Mode | Presentations per gesture | Total seconds | Presentations/s | p50 (ms) | p95 (ms) | p99 (ms) | Max (ms) | Intervals > 25 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| High detail | 118, 117, 120, 115 | 8.168 | 57.54 | 16.631 | 16.631 | 16.632 | 66.524 | 4 |
| Economy | 119, 117, 116, 117 | 8.121 | 57.75 | 16.631 | 16.631 | 16.632 | 33.262 | 2 |

Each mode consists of 17 successive dumps of the map SurfaceView with a reported refresh period of 16,666,666 ns. The standalone summarizer uses the second column (actual presentation), discards zero and pending (`9223372036854775807`) timestamps, and sorts and deduplicates across the entire capture. Only presentations within inclusive instrumentation start/end windows count. It pools consecutive presentation intervals within each gesture, excluding rests and all cross-gesture intervals. The rate divides the count by the sum of actual gesture durations. Percentiles use nearest rank, `ceil(p × N / 100)`, and timings are stored in integer nanoseconds. The count over 25 ms uses a strict threshold. Empty interval sets have null percentiles and maximum. Count an interval only when both consecutive presentations appear together in a snapshot. Disjoint consecutive nonempty snapshots flag possible lost ring history in `snapshot_gaps`. The optional `history_resets` lists empty snapshots immediately following populated ones. Discard runs with either flag for matched comparisons. Overlaps alone cannot prove complete capture. Both historical runs had overlapping snapshots throughout. Input latency, CPU/GPU timings, memory, upload traffic, thermal and energy measurements remain unknown.

Reproduce the historical report offline from the frozen raw inputs. The following extracts exact input files to a temporary directory, runs the same summarizer and checks equality against the recorded reports.

```sh
python3 -B - <<'PY'
import json
from pathlib import Path
import subprocess
import sys
import tempfile

root = Path('benchmarks/mir/vector')
raw = json.loads((root / 'historical-captures.json').read_text())['runs']
expected = json.loads((root / 'historical-results.json').read_text())['runs']
with tempfile.TemporaryDirectory() as directory:
    for mode, inputs in raw.items():
        paths = {kind: Path(directory) / f's71-{mode}-{kind}.txt' for kind in inputs}
        for kind, path in paths.items():
            path.write_bytes(''.join(inputs[kind]).encode('utf-8'))
        report = json.loads(subprocess.check_output([
            sys.executable, '-B', 'scripts/mir_vector_replay.py',
            '--events', str(paths['events']), '--pacing', str(paths['pacing']),
        ]))
        assert report == expected[mode], mode
PY
```

The [edge fix replay](vector/edge-fixed-results.json) preserves accepted timestamps and input hashes for a repeat on 6c864437. Only the earlier historical runs include raw snapshots. Neither sample controls the starting camera and cache state.

### CPH2645 offline sample

The [local measurements](vector/cph2645-20261219.json) support the [December 19 offline check](../../docs/5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance). The file retains consecutive differences of sorted unique SurfaceFlinger presentation timestamps in nanoseconds, elapsed seconds, CPU ticks at 100 Hz, end PSS in KiB and sampled Mir counters. Each sample contains submission nanoseconds, indexed draw count, fallback draw count (null for CPU), resident bytes and uploaded bytes. Use nearest-rank percentiles. Exclude intervals over 200 ms only for the exploratory pacing summary. Count presentations as one plus the number of unfiltered intervals. Divide CPU ticks by elapsed seconds to obtain percent of one core. Upload samples cannot be summed into total traffic.

The landscape sequence used five zoom-in taps, a settling delay and three cycles of opposing 800 ms swipes followed by zoom-in and zoom-out taps. The four runs used Indexed High, CPU High, CPU Economy and Indexed Economy in order. Separate process starts restored the same center, but inertia, disk caches and temperature were uncontrolled. Polling after each action did not preserve overlapping snapshots or precise gesture windows. The package digest and GPU timings are unavailable. Keep these exploratory results outside the matched replay matrix.

### CPH2645 opening scale experiment

The [18 opening trials](vector/cph2645-opening-20261219.csv) on 2026-12-19 used the existing [81.2 MB package](../../docs/5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance) and a temporary instrumented arm64 release at `753208fe` before tile fade-in. APK SHA-256 was `f43ced3727bb7c7d0e8bfbb3b7802ca501d1b53aaf142759255401287a64ce94`. Use the same geographic center, portrait 1080 × 2376, automatic levels, High detail, Day and CPU. Restart the process, wait for the library and tap the card. Do not clear storage. OS caches remain uncontrolled. Battery temperature samples ranged from 29.8 to 30.3 °C.

Multiply the minimum fitted scale before the first tile request. For request 0, bisect the allowed scale interval 32 times with the actual planner, keeping the lowest upper bound whose first placement has stride one. The probe selected 12.52089× on this layout. Trial order was 1/0/4/16/2/8, 8/2/16/4/0/1 and 4/1/8/0/2/16. Planned tiles include entire aligned pages. At 4× eight full pages still require 512 source tiles.

| Scale | Planned tiles | First 1% ms | Center ms | 90% ms | All sampled points ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1× | 1122 | 1265 | 4814 | 6063 | 6282 |
| 2× | 816 | 1254 | 3590 | 4681 | 4878 |
| 4× | 512 | 1947 | 3529 | 3547 | 3547 |
| 8× | 96 | 905 | 929 | 1232 | 1349 |
| Auto | 21 | 330 | 420 | 476 | 502 |
| 16× | 18 | 358 | 403 | 439 | 471 |

Times are medians from library ACTION_UP to PixelCopy callback on the map SurfaceView. Sample 24 × 48 points, waiting 17 ms between callbacks and requests for the first 1.2 s, then 48 ms. Count points whose red/green pair differs from background (15, 20) within the final non-background mask. Center requires 14 of the middle 16 points. The CSV also records plan time and the first settled frame publication (readyMs). Sampling, overlays and scheduling affect the estimate. Small gaps can escape detection and a preview can count as coverage. Physical scanout, final sharpness and per-stage costs remain unknown. The temporary probe was removed. These trials compare different visible areas and cannot establish a rendering speedup at fixed zoom.

### CPH2645 overview at fit

[Six process-cold trials](vector/cph2645-overview-20261219.csv) used the same saved package, Day CPU High, 1080 × 2376 and PixelCopy method above, with tile fade enabled. The actual scale was 1.00923 times minimum in every trial. The window was [0.005954, −0.546461, 0.981793, 1.537242]. All 528 masked points covered the same footprint. Battery temperature was 29.6–29.9 °C. OS caches were uncontrolled. The package stayed on the phone and lacks a digest. Trial order was candidate d, reference d, reference e, candidate e, candidate f, reference f.

| Median ms | Plan | First 1% | Center | 90% | Settled plan | All points |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Reference | 91 | 1128 | 4627 | 5972 | 6203 | 6240 |
| Candidate | 111 | 890 | 1213 | 3475 | 3670 | 3707 |

The instrumented reference at `d18736e1` restored the old ordering and full-size filtering while retaining the new permit acquisition order (APK SHA-256 `b7f53ba6e44286fb7e6b7582d4618d3e2fbcf273b6da59b62e31615dd3b9d9a9`). The instrumented candidate used `043f42ec` (`88887c352fc3f026c37a9cd20cc66f3a0606585622f3d25530ea2321e3cf03f8`). Both read 1,122 tiles, reduced 512 px to 32 px and uploaded 4,604,936 bytes including overlays. Moving from 25 to 36 pages raised upload calls from 28 to 39. Worker microseconds overlap. Reference paint and filter medians were 9.96 and 4.44 worker seconds. Candidate paint includes filtering and took 6.53 worker seconds. Candidate overview generation skipped unused previews. Decode includes any decompression. Upload measures host calls. Queue and GPU times were unavailable.

Final screenshot RGB comparisons used 1080 × 1100 at (0,638), excluding the moving location halo (crop x 540–630, y 280–375 inclusive). In each pair 627 of 3,537,792 channels differed by more than 8, maximum 37, mean absolute difference 0.016 on a 0–255 scale. Page boundaries can differ. A separate candidate check measured plan-to-publication at 1 ms after zooming in and back, 3,638 ms for Night, 0 ms returning to Day and 3,539 ms after leaving and reopening. These timings exclude display latency.

### Workloads for matched release runs

The four definitions specify the OpenFreeMap snapshot observed in the local December 2026 TileJSON, inclusive XYZ tile rectangles for every source level, expected tile counts and an initial north-up camera. The WGS84 selection rectangle uses the centers of the outermost z14 tiles, so rounding the selection to tile coverage yields the specified envelope. The z14 camera center uses fractional XYZ tile coordinates, and its scale is the physical screen width in pixels of one z14 tile. Convert it through the active pyramid's origin and fit scale when setting the viewer camera. The same saved package serves both the dense and edge scenes. The latter starts half a tile inside the northwest corner, leaving the other side of the saved boundary in view during the pinch. Small exercises a two by two neighborhood footprint, dense exercises Rome roads/buildings/labels, and sparse exercises Iceland's rural highlands.

Acquire and retain the listed original PBF payloads in the saved package before collecting device measurements. The snapshot URL may expire. The [captured inputs](#offline-fixture-and-simulator-comparison) use extracted payloads. Verify every expected address exists, record the exact package or sorted tile-address/payload SHA-256 manifest and reuse it across both render paths and all quality settings. A different source revision requires a new recorded scene input. See the [Honor comparison](#honor-rollout-comparison) for the original surface size.

Use the same isolated release configuration, device, map surface size and position, refresh mode, automatic display level selection and Day palette. Select High detail (24-tile budget) or Economy (six-tile budget) before each capture. Disable networking after obtaining the package. Reset the camera to its specified pose, record the actual viewport and verify it is equal for both render paths. For cold runs reopen the same saved scene with empty renderer caches and record the time to settle. For warm runs perform one complete unmeasured gesture sequence, restore the starting pose, then capture. Collect three separate measured trials for each path, mode, cache state and scene, alternating path order. Preserve starting camera, package and APK fingerprints, source revision, surface geometry, backend, and runtime measurements for every trial. Use a Stage 7.1 reference containing the edge fix and a matched GPU candidate. Repeat if the layer changes, trajectory differs or capture completeness is uncertain.

The `pinch-v1` injector in the scene fixture is the exact Java source used for the historical captures. Recover `Pinch.java` and its Android instrumentation manifest by joining their respective arrays of lines from `scenes.json`. Build and install the injector through the owner's Android test setup. It injects horizontal touchscreen gestures centered at physical screen position (960, 1500), beginning with pointer 0 at the left radius and pointer 1 at the right radius. The four gestures alternate radii 200→390, 390→200, 200→390 and 390→200 px. Each emits DOWN, POINTER_DOWN(index 1), 126 linear MOVE events at 16 ms scheduled intervals, POINTER_UP(index 1) and UP. The nominal duration is 2,016 ms, followed by a 650 ms sleep, including after the final gesture. Injection uses asynchronous `UiAutomation.injectInputEvent(event, false)` with uptime milliseconds for event scheduling and `System.nanoTime()` for instrumentation windows. Keep the actual start/end results, since injection overhead changes the measured duration.

Identify the current map SurfaceView with `adb shell dumpsys SurfaceFlinger --list`. Owner capture commands below collect the layer before, during and after instrumentation. Poll frequently enough for the bounded layer ring to overlap (roughly every 500 ms at 60 Hz), and confirm the clock basis and continuity of actual presentations before accepting the report. At higher refresh rates shorten the polling period or capture with FrameTimeline. This short pinch protocol does not replace sustained pacing workloads.

```sh
adb shell dumpsys SurfaceFlinger --latency-clear "$layer"
adb shell dumpsys SurfaceFlinger --latency "$layer" > "$run/pacing.txt"
adb shell am instrument -w test.local.bmapspinch/.Pinch > "$run/events.txt" &
pinch_pid=$!
while kill -0 "$pinch_pid" 2>/dev/null; do
    adb shell dumpsys SurfaceFlinger --latency "$layer" >> "$run/pacing.txt"
    sleep 0.5
done
wait "$pinch_pid"
adb shell dumpsys SurfaceFlinger --latency "$layer" >> "$run/pacing.txt"
python3 -B scripts/mir_vector_replay.py --events "$run/events.txt" --pacing "$run/pacing.txt" --output "$run/report.json"
```

For matched results, preserve the per-gesture evidence alongside frame/image parity, texture uploads, resource costs and recovery measurements as they become available. Evaluate 60 Hz targets of 59–60 presentations/s, p95 ≤ 16.7 ms and max ≤ 33.4 ms using measured gesture windows. The 120 Hz configuration remains exploratory. Simulator comparisons cover images only. Physical iOS presentation timing is unavailable.

Run `python3 -B -m unittest discover -s scripts -p 'test_mir_vector_replay.py'` for the focused host checks.

### Phone flicks

[phone-flicks-v1](vector/flicks.json) supplements the fixed zoom replay with five single-finger swipes at 1080 × 2376. It is a synthetic stress test. Use the same injection clock and pointer properties as pinch-v1. Send DOWN at the first point and one MOVE at each subsequent absolute offset in milliseconds from DOWN. Release at the last coordinates immediately after the final MOVE. Sleep for the specified pause after each UP. Record actual DOWN-to-UP windows separately from pauses. The short gaps interrupt motion and the final stationary segment limits release velocity. Include a post-release observation for the last swipe. Preserve unfinished or missing observations. Avoid interpreting latency to a settled tile plan as time to final pixels.

### Offline fixture and simulator comparison

On 2026-12-19 the [small](vector/20261219/small.txt), [dense and edge](vector/20261219/dense.txt) and [sparse](vector/20261219/sparse.txt) manifests captured the scene snapshot above. Each row gives z, x, y, uncompressed PBF size and SHA-256 in numeric XYZ order. Fetch with HTTP decompression and verify each row. All 248 distinct payloads matched the Android APK and iOS simulator app byte for byte. The temporary hosts loaded local assets directly. These runs exclude package I/O, network delivery and decompression. No map data is distributed here.

The [iOS comparison](vector/20261219/ios.json) used iPhone 17 Pro simulator, iOS 26.0, bgfx Metal and an instrumented Debug host at `043f42ec`. Launch each scene and quality separately with CPU then Indexed. Capture at four seconds. The hashes cover full PNGs. ImageMagick AE counts changed pixels in the 1206 × 2210 crop at (0,210). MAE and RMSE are normalized. The last logged draw counts are fallback then indexed. Dense Economy matched with six fallback and zero indexed draws. Small Economy also ended on fallback only but its captures differed. Seven of eight pairs differed, with the largest MAE of 0.0216 on Small High. These independent captures cannot isolate rasterization from timing, labels or overlays and do not establish pixel parity.

### CPH2645 controlled replay

[Pinch trials](vector/20261219/runs.csv) and [gesture timestamps](vector/20261219/runs.json) cover 96 captures on 2026-12-19. Use the offline fixture above with the automatic vector detail source, inspection enabled, Day, portrait 1080 × 2376 and Android bgfx. Both paths used the same temporary arm64 Release at `043f42ec`, SHA-256 `11e961e758d08d535a46d35f54221a96c535b9b5b5a902721a7502725b1b243a`. The app loaded the PBF assets without Internet permission. For this phone move the pinch-v1 center to (540,1188). The original tablet protocol remains separate. Limit the display to 60 Hz and verify the actual layer period during capture. Restore the original mode afterwards.

For each repetition 1–3 traverse small, dense, sparse and edge in order. Within each scene run High then Economy. Start with CPU if the sum of repetition, zero-based scene index and Economy flag is odd, otherwise start with Indexed. Start a fresh process for each pair of cold and warm captures. Wait for a nonempty settled plan and 650 ms. Take the [initial comparison](vector/20261219/android.json) in repetition one before the first pinch, cropping 1080 × 2112 at (0,132) for the same metrics as iOS. Restore the camera, play an unmeasured sequence and restore it again, waiting 650 ms after each reset. Verify the logged viewport at the start of both captures. A transient focus loss before input caused a restart. OS caches were uncontrolled. Battery samples were 31.1–32.6 °C.

#### Reading the trials

Keys give scene, Economy flag, Indexed flag, repetition and cache state. The CSV records initial normalized center and fitted scale multiplier. Cold open time runs from the harness open log to the last settled plan logged before input. Poll the SurfaceView every ~350 ms plus shell overhead. Remove only leading snapshots entirely before the first DOWN. Keep hashes of the complete events and pacing text. Require overlapping snapshots without resets and verify all gesture timestamps against the untrimmed dumps. The JSON arrays give start, end, first actual presentation and successive intervals in ns for each gesture. Count only within-gesture intervals, including stalls. Use nearest-rank percentiles. Divide ticks at 100 Hz by elapsed seconds for CPU percent of one core. This includes instrumentation startup, pauses and polling. PSS is one end sample in KiB. Submission logging ran every frame. Samples in gesture windows count indexed and fallback draws and report peak logical resident and per-sample upload bytes. They do not measure total traffic, GPU time or energy.

| Median across 24 captures | Presentations/s | p95 ms | Submission p95 ms | CPU % | PSS MiB | Intervals >25 ms / total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| High CPU | 57.34 | 16.647 | 6.00 | 50.5 | 164.1 | 72 / 11156 |
| High Indexed | 57.16 | 16.648 | 7.77 | 45.7 | 184.3 | 92 / 11131 |
| Economy CPU | 57.27 | 16.646 | 6.29 | 43.6 | 112.1 | 65 / 11176 |
| Economy Indexed | 56.98 | 16.647 | 7.31 | 45.5 | 116.8 | 82 / 11112 |

No run reached 59 presentations/s. Eleven exceeded 33.4 ms at least once, with a worst interval of 49.94 ms. Indexed fallback accounted for 44,115 of 155,768 observed draws in High and 22,959 of 57,049 in Economy. All eight image pairs differed. Small High had the largest normalized MAE (0.0305). Two Economy pairs differed even with only fallback draws in the last sample.

#### Interrupted motion on CPH2645

[Swipe trials](vector/20261219/bursts.csv), [gesture timestamps](vector/20261219/bursts.json) and [settled poses](vector/20261219/swipe-poses.json) repeat the same cold and warm procedure with [phone flicks](#phone-flicks) on dense only. Treat dense as scene index zero here. A USB interruption required repeating one process. Each pose entry gives the last nonempty settled publication time relative to UP in ns, x, y and scale before the next gesture or the end of observation. Null means no such publication. The camera can continue moving during a settled plan. Inertia produced different final centers (x 0.857–0.888), so these are stress samples. The last plan settled 51–75 ms before final release during the stationary hold in all 24 captures. This does not measure final presentation or fade completion.

| Six captures per cell | Median presentations/s | Intervals >25 ms / total | Worst ms |
| --- | ---: | ---: | ---: |
| High CPU | 50.45 | 18 / 237 | 49.94 |
| High Indexed | 48.64 | 17 / 227 | 49.93 |
| Economy CPU | 52.97 | 13 / 247 | 33.30 |
| Economy Indexed | 49.23 | 18 / 234 | 66.59 |

The five short windows include input onset and a hold. Avoid comparing the rates directly with long pinches or extrapolating to typical user behavior.

### Honor rollout comparison

[Honor ROD2-W09 trials](vector/20261219/honor.csv), [gesture timestamps](vector/20261219/honor.json) and [initial image metrics and draw statistics](vector/20261219/honor-images.json) use the [same capture procedure](#cph2645-controlled-replay) with the original 1920 × 3000 surface, 60 Hz layer and unmodified pinch-v1. The isolated arm64 Release at `b9fa93da` used bgfx, the same offline assets and both paths in one APK (SHA-256 `64d7765d3d1a004dbcc996f74135e4a5c06903a6a5e6ba86463d75361509743f`). Battery samples ranged from 27.0 to 28.0 °C. A USB interruption required repeating the final Edge Economy Indexed process. The tables include only complete captures. The 384 last settled pinch poses matched the expected center to six decimal places and the 1.95× and 1× scale ratios to four. Phone scale ratios deviated by up to 0.04% at that precision. Intermediate gesture delivery can vary. Compare paths within each device. The two builds differ in native scratch allocation and overview handling.

| Median across 24 captures | Presentations/s | p95 ms | Submission p95 ms | CPU % | PSS MiB | Intervals >25 ms / total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| High CPU | 57.24 | 16.631 | 10.18 | 37.9 | 336.4 | 164 / 11074 |
| High Indexed | 52.21 | 33.262 | 14.66 | 34.5 | 361.3 | 1654 / 9430 |
| Economy CPU | 57.46 | 16.631 | 9.65 | 34.2 | 302.8 | 117 / 11145 |
| Economy Indexed | 57.17 | 16.631 | 11.86 | 34.6 | 308.3 | 318 / 10935 |

| Median presentations/s, six captures per cell | High CPU | High Indexed | Economy CPU | Economy Indexed |
| --- | ---: | ---: | ---: | ---: |
| Small | 56.68 | 34.31 | 57.14 | 57.22 |
| Dense | 56.83 | 54.27 | 57.50 | 57.21 |
| Sparse | 57.64 | 55.36 | 57.54 | 57.28 |
| Edge | 57.30 | 51.80 | 57.53 | 53.99 |

All captures fell below 59 presentations/s. Twenty-nine exceeded 33.4 ms at least once. Worst intervals reached 49.89 ms for CPU and 66.53 ms for Indexed. Observed fallback counts were 29,456 of 124,077 draws in High and 30,921 of 55,456 in Economy. Small High Indexed ranged from 33.29 to 34.54 presentations/s. Seven of eight initial image pairs differed within 1920 × 2700 at (0,150). Dense Economy had matching pixels and six fallback draws with no indexed draws in the last sample.

For a separate Dense High recovery check, start each path, wait four seconds, press Home for two seconds and return with the same singleTop intent and pose. Verify unchanged process and session, a new SurfaceView layer and the same path. After four seconds each crop matched its own pre-background pixels exactly. Indexed reported four indexed and eleven fallback draws before and after. An earlier launcher intent opened the default scene in a new activity and was excluded. This check covers surface replacement. Forced device loss, severe memory pressure and sustained pacing remain unverified on hardware.

### Verification for the retain decision

Use JDK 21, the Android SDK and the iOS simulator toolchain. These focused checks passed during the overview and rollout work. Set `jni` to an isolated build directory. The Lab tests exercise the paired guard added after the independent captures. Rebuild the ordinary arm64 profile after temporary instrumentation is removed.

```sh
clang++ -std=c++20 -Wall -Wextra -Werror -O3 -Imir/native/include mir/native/tests/vector/contours_test.cpp mir/native/src/vector/contours.cpp -o "$TMPDIR/contours" && "$TMPDIR/contours"
cmake -S mir -B "$jni" -G Ninja -DMIR_HOST_JNI=ON -DBUILD_TESTING=OFF
cmake --build "$jni" --target mir_core -j4
./gradlew -p mir --offline --console=plain --max-workers=4 -Pmir.jniHostDir="$jni" -Pmir.mobile=true :mir-core:jvmTest --tests '*VectorMeshTest' --tests '*TileStream*' :mir-core:iosSimulatorArm64Test --tests '*VectorMeshTest' --tests '*TileStream*'
./gradlew --offline --console=plain --max-workers=3 -Pmir.lab=true :core:map-engine:testAndroidHostTest --tests '*VectorLabStateTest' :feature:viewer:testAndroidHostTest --tests '*VectorLabDisplayTest'
python3 -B -m unittest discover -s feature/viewer/src/mirLabTest/python -p 'test_vector_lab_controls.py'
./gradlew --offline --console=plain --max-workers=4 -Pandroid.injected.build.abi=arm64-v8a -Pmir.lab=false :androidApp:assembleRelease
./gradlew --offline --console=plain --max-workers=4 -Pmir.lab=false :core:map-engine:testAndroidHostTest --tests '*MirTileFramesTest' --tests '*MirLayerParityTest' :core:map-engine:iosSimulatorArm64Test --tests '*OfflineVectorFrameTest' --continue --tests '*MirIosGraphicsTest'
python3 -B -m unittest discover -s scripts -p 'test_mir_vector*.py'
```

### Honor motion baseline

The [40 horizontal swipes](motion/honor-20261220.csv) were recorded on 2026-12-20 on Honor ROD2-W09 at 3000 × 1920, 400 dpi and 60 Hz. Compare the Stage 7.2 [Honor APK](#honor-rollout-comparison) on Dense High CPU with Yandex Maps 32.1.3 on a stationary city map away from the location indicator. The apps show different content. This comparison concerns displacement only.

For each app run two blocks, numbered 2 and 3. Use the pinch-v1 injector's single touchscreen pointer with zero radius. Start at (1500 − dx/2, 800), move horizontally by +320 then −320 px for each case. Schedule equal MOVE increments at absolute 8 ms offsets over 320 ms with a 160 ms hold, then 800, 320, 160 and 80 ms with immediate UP. Restore the Bmaps starting camera before each swipe. On the reference map alternate direction without resetting. Exclude pilots with independent camera movement and repeat interrupted instrumentation. Nominal speed is displacement divided by requested duration. Actual MOVE timing can bunch, particularly at the start of short swipes.

Record 5 s at 1200 × 768 and 16 Mbit/s. Estimate horizontal shifts between successive grayscale frames using normalized template correlation in four horizontal strips over the central map (11–89% width and 24–68% height). Match the central half of each strip within ±4 vertical pixels, take the median horizontal offset and scale by 2.5. Sum signed offsets in the swipe direction. Subtract 320 px for extra travel. The tail estimate runs from crossing 315 px to first reaching within 5 px of final travel, with a zero floor. It does not measure UP latency. minMatch records the minimum median correlation. The hold control showed up to 6 px residual travel.

| Nominal px/s | Bmaps median extra px | Reference median extra px |
| ---: | ---: | ---: |
| 400 | 78 | 18 |
| 1000 | 188 | 75 |
| 2000 | 376 | 299 |
| 4000 | 777 | 1188 |

At 4000 px/s Bmaps ranged from 715 to 1123 px. Keep this spread visible when evaluating velocity estimation. These small samples on one device motivate a candidate curve. They cannot establish a universal model or the reference app's internal implementation.

### Honor inertia trial

On 2026-12-20 repeat the [baseline inputs](#honor-motion-baseline) on the same tablet using an isolated arm64 Bmaps release harness with the Dense fixture, CPU High, inspection enabled and the gesture code in `1ffa89bc`. Set `setAdaptiveInertia(false)` for current and `true` for candidate. Run current, candidate, candidate, current in four blocks of ten. Reset the camera before each swipe. Read the last settled viewport 2.2 s after injection. For the 3000 × 1920 viewport at scale 20/3, extra travel in pixels is `(0.765625 - finalCenterX) * 12800 * sign(dx) - 320`. The [40 observations](motion/honor-inertia-20261220.csv) measure camera displacement. The reference baseline used video, so small differences across methods are inconclusive. Neither method measures input latency.

| Nominal px/s | Current median extra px | Candidate median extra px |
| ---: | ---: | ---: |
| 400 | 75 | 11 |
| 1000 | 188 | 66 |
| 2000 | 386 | 261 |
| 4000 | 741 | 1279 |

Hold controls stayed within 4 px. At 4000 px/s current ranged from 711 to 764 px and candidate from 924 to 1480 px. The final candidate swipe reached the center limit x = 0.90625 and stopped the harness. Retain the logged endpoint as an edge stop and resume with the last current block. The unrestricted distance for that swipe is unknown. Before tuning the curve, repeat on wider bounds and capture actual event timestamps and estimated release velocities. Check the sample matrix with `python3 -B -m unittest discover -s scripts -p test_mir_motion.py`.

### Honor release replay

The [24 traces](motion/honor-release-20261220.csv) use the same Dense fixture and experimental trajectory as the [inertia trial](#honor-inertia-trial), with scale doubled to 40/3 so the center can travel 3600 px in either direction. A temporary harness logged Compose positions and event uptime, release velocity and camera state. Each entry in `samplesMsX` gives milliseconds since DOWN and horizontal displacement in pixels, including UP. `driftPx` measures signed total travel from the last DOWN at the starting scale. The two profiles are separate injections with nominally identical timing.

Cases 0–5 alternate 320 px swipes over 80 ms. In case 5 the old estimator reported +141 px/s for a leftward swipe. Its recorded points are a regression test. The experimental estimator gave the correct direction in all six repeats, with absolute speeds 3951–4000 px/s and extra travel 1171–1200 px. Cases 6–8 start another gesture 120 ms after UP. Hold still for 20 steps of about 8 ms, reverse 240 px, or expand the finger separation from 400 to 800 px around screen center. The second DOWN stopped the fling, the reverse produced negative velocity, and the pinch doubled scale without horizontal drift. Cases 9–11 repeat the slower releases. These synthetic checks do not establish owner preference.

### Honor worker comparison

On 2026-12-20 run the [Dense fixture](#honor-rollout-comparison) on Honor ROD2-W09 at 3000 × 1920 and 60 Hz. Use the isolated release harness at the [release replay](#honor-release-replay) pose, CPU High, no inspection, default gestures, before the queue and progressive zoom changes. Set the dense paint dispatcher limit to N and the outer read semaphore to max(4, N) in the harness only. Restart the process for each trial, retaining OS caches. Run each gesture in four balanced blocks with limits in order 2/4/12/8, 4/8/2/12, 8/12/4/2 and 12/2/8/4. The [32 runs](motion/honor-workers-20261220.csv) include all trials.

Use monotonic log timestamps around each dense decode and paint call. Peak counts overlapping calls, including any preemption. Measure from the harness open marker to the first paint end and to the first settled plan of 15 tiles. Neither timestamp confirms display. After settling, inject a 600 px horizontal swipe over 160 ms, or move two pointers right by 6 px every 8 ms for 800 ms while reducing their separation from 800 to 400 px over the first 160 ms. During the zoom, measure the span from first paint start to last paint end for the 12 replacement tiles. During pan only 3–6 paints start and at most three overlap. The last pan at limit 12 ended capture during the last three paints, so its span is blank.

| Limit | Peak at open | First paint end, ms | Settled plan, ms | Zoom paint span, ms |
| ---: | ---: | ---: | ---: | ---: |
| 2 | 2 | 129.5 | 500.0 | 182.6 |
| 4 | 4 | 147.6 | 370.6 | 133.6 |
| 8 | 8 | 155.8 | 333.4 | 100.9 |
| 12 | 8 | 171.9 | 330.8 | 103.2 |

Times are medians over eight opens or four zooms per limit. Count actual SurfaceView presentations from SurfaceFlinger in the first 700 ms after the Compose DOWN log. Each run had 39–40 frames and zero or one interval above 25 ms. The first presentation can contain earlier work. These short captures cannot establish input latency or sustained pacing. A higher limit helped completion while delaying the first paint. Twelve did not achieve more concurrency than eight. This single tablet experiment changes two limits together and excludes MBTiles I/O, sustained thermal load and peak memory measurements.

### CPH2645 worker comparison

Repeat the [Honor comparison](#honor-worker-comparison) on 2026-12-20 with the same pre-priority loader and whole-grid transition at `082ce62a`. The [32 phone trials](motion/cph2645-workers-20261220.csv) use the same local Dense assets and worker settings. Center a 1688 × 1080 map on the 2376 × 1080 landscape display. Scale the gesture coordinates relative to the map by 1080/1920. Pan 338 px over 160 ms, or move 337.5 px over 800 ms while reducing finger separation from 450 to 225 px over the first 160 ms.

SurfaceFlinger reported a period of 8,333,333 ns. A pilot that read the presentation history only after motion lost the beginning of the swipe. Discard that pilot and merge five overlapping latency dumps per run, polling every 280 ms and deduplicating actual presentation timestamps. Use the same 700 ms window from Compose DOWN as on Honor. Report gaps above 12.5 ms (1.5 refresh periods) alongside the 25 ms counts. Polling can affect timing. Compare worker limits within each device.

All 32 opens matched the 15 Honor tile keys. All 16 zooms matched the 12 replacement keys. Pan started three or six new paints. Each limit has eight opens and four zooms. Times are medians in milliseconds. Gap counts pool the four zoom windows.

| Limit | Peak at open and zoom | First paint end | Settled plan | Zoom paint span | Zoom gaps >12.5 ms | Zoom gaps >25 ms |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 2 | 2 | 114.4 | 363.2 | 174.5 | 21/286 | 0 |
| 4 | 4 | 122.7 | 279.9 | 129.7 | 14/292 | 1 |
| 8 | 8 | 128.7 | 261.9 | 89.9 | 22/286 | 1 |
| 12 | 8 | 152.4 | 262.2 | 90.4 | 21/286 | 2 |

Eight reduced time to a settled plan by 28% and zoom paint span by 49% relative to two, at the cost of 14 ms to the first paint end. Twelve again peaked at eight. Four had fewer gaps over 12.5 ms during zoom in this small sample. The data support testing eight as a ceiling. They do not establish smoother motion, validate dynamic switching or measure visible completion on a saved map. Check the sample matrix with `python3 -B -m unittest discover -s scripts -p test_mir_motion.py`.

### Honor fixed admission trials

At `c5c0fdc2` repeat the [Honor Dense replay](#honor-worker-comparison) on ROD2-W09, 3000 × 1920, 60 Hz, eight online processors. The isolated offline release harness selects the fixed Lab option before starting the renderer. Keep inspection on for every run, including Standard. Use one pane, CPU, high detail and the same 15 visible tiles. Check thermal status zero and at least 2,000,000 KiB available before each launch. Force-stop the test package between runs. Follow the [28 recorded runs](motion/honor-admission-20261220.csv) in block and position order. Exclude the pilot. The historical comparison used different instrumentation and scheduling.

Measure from the harness open timestamp to each dense paint return and the first complete frame update. Both are CPU events. After launch wait 1.35 s, inject a horizontal 600 px swipe over 160 ms and collect SurfaceFlinger presentations for the first 700 ms from DOWN. Read process VmHWM after motion. Report inclusive quartiles in milliseconds, median peak RSS in MiB and pooled gaps over 25 ms. Peak counts overlapping paint calls. For paired differences take the median within-block delta against Standard and the 2.5% and 97.5% nearest-rank percentiles across all 256 ordered block resamples. Four blocks only support exploratory estimates.

| CPU / requests | Peak | First Q1 / median / Q3 | Complete Q1 / median / Q3 | Peak RSS | Long gaps |
| --- | ---: | --- | --- | ---: | ---: |
| Standard | 2 | 166.6 / 169.6 / 171.4 | 506.4 / 508.1 / 511.8 | 335.5 | 11/104 |
| 2 / 4 | 2 | 163.1 / 165.8 / 170.2 | 508.1 / 514.2 / 518.1 | 338.4 | 11/106 |
| 2 / 8 | 2 | 162.5 / 166.5 / 171.5 | 512.5 / 517.5 / 524.9 | 338.1 | 6/95 |
| 4 / 4 | 4 | 169.6 / 173.5 / 177.9 | 381.4 / 386.2 / 398.7 | 345.2 | 13/112 |
| 4 / 8 | 4 | 161.0 / 165.1 / 173.4 | 388.8 / 391.5 / 400.2 | 347.8 | 13/95 |
| 8 / 4 | 4 | 182.0 / 187.6 / 196.6 | 395.4 / 403.7 / 413.8 | 346.6 | 12/109 |
| 8 / 8 | 8 | 196.9 / 206.5 / 215.1 | 368.8 / 372.5 / 383.1 | 356.1 | 12/117 |

At 4/4 the paired complete delta was −127.8 ms (95% interval −130.3 to −79.2) and first paint +1.7 ms (−6.8 to +25.4). At 8/8 the deltas were −133.7 ms (−155.3 to −100.4) and +36.9 ms (+28.1 to +46.7). The 8/4 cell reaches the same cap as 4/4. Variation between these cells cautions against ranking close results. This fixture does not establish improved pacing, real saved-map latency, zoom performance or safe sustained capacity.

### Honor adaptive startup

Repeat the [fixed protocol](#honor-fixed-admission-trials) at `093f156b` in one fresh isolated release build. Use the [16-run crossover](motion/honor-startup-20261220.csv) for all comparisons below. Each condition occupies each position once. Do not pool the two builds. In all four adaptive traces two paints began before the first paint ended and peak overlap reached four.

| Mode | First Q1 / median / Q3, ms | Complete Q1 / median / Q3, ms | Median peak RSS, MiB | Gaps over 25 ms |
| --- | --- | --- | ---: | ---: |
| Standard 2/4 | 173.2 / 183.7 / 193.5 | 526.3 / 538.8 / 553.8 | 338.7 | 8/106 |
| Fixed 4/4 | 182.0 / 183.6 / 186.0 | 386.0 / 403.0 / 420.3 | 347.7 | 12/102 |
| Fixed 8/8 | 206.9 / 218.6 / 224.4 | 371.2 / 376.2 / 378.8 | 359.6 | 8/110 |
| Adaptive startup | 176.1 / 181.6 / 184.9 | 412.9 / 415.7 / 421.4 | 345.5 | 10/110 |

Against Standard, adaptive startup reduced median batch time by 22.8%. Paired median differences were −121.0 ms (95% interval −154.8 to −94.3) for the batch and −2.1 ms (−37.1 to +27.1) for first paint. The first-paint interval includes regressions larger than 10%. Adaptive took 3.1% longer than fixed 4/4 and 10.5% longer than fixed 8/8 by median batch time. The latter exceeds the provisional 10% margin. The fraction of long gaps also rose from 7.5% to 9.1% versus Standard. These small samples support further investigation only. No fixed or adaptive mode has cleared the sustained stability gate here.

### Phone adaptive startup

On 2026-12-20 compare [CPH2645](motion/cph2645-startup-20261220.csv) and [SM-S9210](motion/sm-s9210-startup-20261220.csv) using the [Honor startup protocol](#honor-adaptive-startup) with the following changes.

- Use the same offline high-detail CPU scene at full landscape width, 2376 × 1080 and 2340 × 1080 respectively. Both phones report SM8650 and eight online processors. Compare within each device. The wider viewport covers 21 opening tiles, versus 15 in the tablet experiment.
- Use the isolated release harness on `093f156b` with inspection enabled in every mode. Batch timestamped paint messages in memory and flush at 2600 characters or a complete update. Individual log messages went missing on CPH2645. Exclude all pilots and the Samsung series with the original logger. The common APK SHA-256 is `60fadf079200d1bae4119cd31bd9aa1ca35804898e3e7ff41860b91aebaabb29`.
- Check thermal status zero and record MemAvailable before each launch. Require more than 1,000,000 KiB on both phones for this trial. Samsung started below the tablet protocol's 2,000,000 KiB threshold. This screen does not enforce a memory budget or detect every transient throttle.
- Repeat the four balanced blocks once per gesture. Launch a fresh process for every observation. Swipe from (1019, 540) by 338 px over 160 ms. For the second set, start two pointers around (1188, 540), halve separation from 450 to 225 px over 160 ms and translate the midpoint 337.5 px over 800 ms. Use the same absolute input coordinates on both phones.
- Merge six SurfaceFlinger latency dumps sampled at 250 ms intervals. Deduplicate actual presentation timestamps in the first 700 ms from the logged Compose DOWN. Count gaps above 1.5 refresh periods (12.5 ms at 120 Hz). The first presentation after DOWN may show earlier work. Polling can affect pacing. During zoom this window excludes the last 100 ms of contact.
- Pool the eight opens per mode. Report CPU time from the open marker to first paint return and first complete plan. Peak RSS includes the subsequent gesture. Report motion separately by gesture over four runs. Paint span measures elapsed time from the first paint start to the last paint end following DOWN. Neither CPU metric measures displayed coverage.

All 64 runs had identical opening keys and a reported 8,333,333 ns period. Every swipe started three new paints and every zoom started 15. All adaptive opens started two paints before the first return and reached four overlapping paints. The fixed modes peaked at their selected CPU limits. Opening columns show inclusive Q1 / median / Q3. RSS and zoom span are medians. Gap counts pool the four windows per gesture.

| Phone and mode | First paint, ms | Complete plan, ms | Peak RSS, MiB | Zoom span, ms | Long gaps on pan | Long gaps on zoom |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| CPH2645 Standard 2/4 | 158.6 / 161.0 / 163.3 | 478.8 / 493.5 / 510.7 | 323.2 | 211.2 | 38/277 (13.7%) | 46/264 (17.4%) |
| CPH2645 Fixed 4/4 | 156.2 / 161.3 / 168.0 | 357.6 / 385.0 / 402.1 | 327.6 | 150.6 | 39/274 (14.2%) | 37/268 (13.8%) |
| CPH2645 Fixed 8/8 | 166.9 / 173.1 / 193.0 | 330.9 / 338.4 / 358.1 | 343.9 | 112.5 | 51/263 (19.4%) | 55/248 (22.2%) |
| CPH2645 Adaptive | 149.8 / 157.3 / 160.6 | 378.2 / 389.4 / 394.1 | 327.9 | 164.0 | 38/277 (13.7%) | 45/260 (17.3%) |

| Phone and mode | First paint, ms | Complete plan, ms | Peak RSS, MiB | Zoom span, ms | Long gaps on pan | Long gaps on zoom |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| SM-S9210 Standard 2/4 | 142.7 / 151.4 / 162.0 | 515.5 / 519.1 / 538.1 | 276.1 | 183.9 | 15/304 (4.9%) | 20/285 (7.0%) |
| SM-S9210 Fixed 4/4 | 144.3 / 163.0 / 179.8 | 378.6 / 415.2 / 428.4 | 290.6 | 144.6 | 20/298 (6.7%) | 22/278 (7.9%) |
| SM-S9210 Fixed 8/8 | 171.9 / 181.5 / 194.0 | 354.5 / 378.1 / 396.8 | 305.3 | 108.9 | 12/306 (3.9%) | 22/278 (7.9%) |
| SM-S9210 Adaptive | 143.0 / 147.9 / 152.0 | 401.9 / 405.2 / 424.8 | 294.0 | 154.3 | 11/305 (3.6%) | 17/288 (5.9%) |

Adaptive startup shortened median preparation of the whole scene by 21.1% on CPH2645 and 21.9% on SM-S9210 versus Standard. For each device and metric subtract Standard from Adaptive in each matched block. Take the median of those eight differences and the nearest-rank 95% percentile interval over all 65,536 ordered resamples of four blocks with replacement per gesture, keeping the gestures separate during resampling.

| Phone | First paint paired delta, ms | Complete plan paired delta, ms |
| --- | ---: | ---: |
| CPH2645 | −3.7 [−6.0, +3.3] | −96.4 [−146.0, −79.5] |
| SM-S9210 | −2.6 [−22.2, +8.7] | −114.2 [−149.2, −101.4] |

The first-paint intervals include zero. Fixed 8/8 minimized batch and zoom times but increased RSS and delayed first paint, especially on SM-S9210. CPH2645 showed more long gaps with 8/8 during both gestures. Fixed 4/4 had a shorter zoom span than adaptive startup on both phones. The long-gap counts are descriptive, with only four runs per gesture and correlated intervals within runs. These short trials on two phones reporting the same processor cannot establish scaling across processor classes, sustained thermal stability or time to visible coverage on a saved map.

### Honor raster startup

On 2026-12-20 compare the existing raster loader at `6370e1dd` with the adaptive candidate on Honor ROD2-W09, 3000 × 1920 at 60 Hz. In the [recorded runs](motion/honor-raster-startup-20261220.csv) Standard uses the original four outer slots with no separate raster preparation cap. Adaptive uses the [same startup rules as vector tiles](../../docs/9_MAP_ENGINE.md#tile-loading-and-transitions). This baseline differs from the two-painter vector baseline.

- Use the isolated arm64 release replay with Lab and inspection off. Read the packaged Blue Marble JPEG pyramid from memory, levels 0–4, 256 px tiles. Start at (0.5, 0.53125) with requested scale 7.5. For the second scene add a PNG overlay at opacity 0.55. For local pixel coordinates x and y the straight RGB channels are x, y and x XOR y with alpha (x + y) modulo 192. Encode once before opening. The test exercises validation, decoding, compositing and presentation without storage or network latency.
- Use four balanced blocks per gesture, one fresh process per condition in each block. Follow CSV position order. Exclude screenshot checks from timing. Check thermal status zero and more than 2,000,000 KiB available before every run. Take the peak RSS from VmHWM after motion.
- Use the [Honor swipe](#honor-fixed-admission-trials) or move the midpoint from (1500, 960) by 600 px over 800 ms while reducing finger separation from 800 to 400 px over the first 160 ms. Count actual SurfaceFlinger gaps over 25 ms within 700 ms of logged DOWN. The zoom gesture continues beyond that window.
- Record CPU time to first decode return, first complete plan and last complete plan before DOWN. The single layer displays 12 base tiles and refines from eight child decodes. Two layers use 24 decodes. Pan adds three or six decodes respectively. Zoom adds 24 in both cases. Span includes time between the first and last decode during camera motion, including gaps waiting for new demand. These timestamps measure CPU preparation only.
- Compare the pilot and candidate separately. The candidate defers the native ramp until useful coverage and shares its active limit with other sessions. Both series use a single viewer. The system force-stopped the harness twice before sampling, once in each of the first two series. Rerun both positions. Exclude a portrait launch before the second series and keep the tablet in landscape throughout the recorded series.
- Repeat zoom in eight balanced blocks (Warm) after allowing fully covered overlapping zooms to start at the demand-limited ceiling. This change only affects scale changes. Each opening still uses a fresh process. The CSV also records the last decode relative to DOWN to distinguish gesture onset from decode span.

Medians are in milliseconds except peak RSS in MiB. Gap columns show intervals over 25 ms divided by observed intervals.

| Series | Scene | Mode | First decode | Complete plan | Final update | Peak RSS | Zoom span | Pan gaps | Zoom gaps |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Pilot | JPEG | Standard | 66.1 | 149.4 | 284.0 | 237.9 | 84.0 | 4/152 | 0/156 |
| Pilot | JPEG | Adaptive | 68.8 | 150.1 | 283.9 | 237.5 | 93.2 | 1/155 | 0/156 |
| Pilot | JPEG + PNG | Standard | 62.4 | 177.2 | 177.2 | 242.1 | 89.4 | 0/156 | 0/156 |
| Pilot | JPEG + PNG | Adaptive | 65.3 | 174.8 | 174.8 | 242.5 | 81.8 | 0/156 | 0/156 |
| Candidate | JPEG | Standard | 61.5 | 140.7 | 274.6 | 235.5 | 83.9 | 4/152 | 0/156 |
| Candidate | JPEG | Adaptive | 56.3 | 136.2 | 266.0 | 235.7 | 93.2 | 3/153 | 0/156 |
| Candidate | JPEG + PNG | Standard | 54.4 | 164.4 | 164.4 | 241.2 | 81.2 | 0/156 | 0/156 |
| Candidate | JPEG + PNG | Adaptive | 57.5 | 161.1 | 161.1 | 240.8 | 97.2 | 0/156 | 0/156 |
| Warm | JPEG | Standard | 66.7 | 142.7 | 270.6 | 245.6 | 82.9 | — | 0/312 |
| Warm | JPEG | Adaptive | 64.4 | 145.0 | 274.6 | 244.6 | 85.5 | — | 0/312 |
| Warm | JPEG + PNG | Standard | 62.3 | 164.2 | 164.2 | 248.6 | 89.3 | — | 0/312 |
| Warm | JPEG + PNG | Adaptive | 62.2 | 164.0 | 164.0 | 248.3 | 82.2 | — | 0/312 |

The candidate extended median zoom span by 11% for JPEG and 20% for two layers. Warm reduced those differences to +3% and −8%. From DOWN to the last zoom decode the Warm medians were 159.8 vs 160.0 ms for JPEG and 158.3 vs 159.7 ms for two layers (Standard vs Adaptive). No Warm interval exceeded 25 ms. All scenes matched the expected tile keys across modes. In separate settled captures before gestures, the two modes matched pixel for pixel in the 3000 × 1680 screen region excluding 120 px at each horizontal edge.

Use the common startup policy based on these short comparisons. The small samples leave uncertainty. For example, resampling eight paired Warm blocks with replacement 10,000 times (Python random seed 73, percentile interval) gives an approximate 95% interval of +1.4% to +16.3% for the JPEG zoom span change. These trials establish neither a general raster speedup nor performance on disk-backed maps or under sustained load.

### Honor motion feedback

On 2026-12-20 the isolated release harness ran the [Dense scene](#honor-rollout-comparison) on Honor ROD2-W09 at 3000 × 1920. All 36 SurfaceFlinger reports gave 16,666,666 ns. Build from `e5b1d55b` with the [release settings](#honor-release-replay), CPU, Day, High detail, inspection off and capture enabled at 60 Hz. The harness read packaged PBF assets without networking. Start each trial in a fresh process. Wait 1.35 s after launch. Move two contacts from radius 400 to 200 px in 20 steps over 160 ms, moving the center from (1500, 960) by +6 px per step. Lift at center x = 2100. Collect the layer timestamps after 850 ms.

The [four complete blocks](motion/honor-feedback-20261220.csv) rotate the order shown by the position column. All starts used the same 15 keys. Each pinch ended with 20 draws. Intermediate work varied with event delivery. Android stopped the harness during block five. Exclude that whole block. Standard is the historical baseline. Adaptive is startup only. Feedback adds motion windows. The number after Outer caps concurrent requests.

First and grid measure CPU paint return and complete frame update from the open marker. Pinch measures DOWN to the last settled update in the capture. Gaps are the per-run percentage of consecutive SurfaceFlinger presentation timestamps over 25 ms within 700 ms of DOWN. Report medians (inclusive quartiles) and maximum process VmHWM. These timings do not establish which tiles were displayed or input-to-photon latency.

| Mode | First ms | Grid ms | Pinch ms | Gaps % | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| Standard | 166.3 (161.7–170.8) | 548.9 (545.0–555.5) | 446.0 (439.6–452.9) | 6.1 (5.3–6.8) | 310.7 |
| Cpu2Outer4 | 156.5 (153.2–159.4) | 552.8 (533.7–572.8) | 444.9 (439.7–449.9) | 7.9 (6.0–10.3) | 307.1 |
| Cpu4Outer4 | 168.2 (160.5–176.1) | 416.4 (407.1–434.8) | 415.7 (405.5–426.8) | 8.0 (6.6–9.5) | 311.3 |
| Cpu8Outer4 | 181.6 (174.4–185.0) | 422.8 (420.2–431.5) | 421.9 (412.8–426.1) | 11.6 (10.3–12.9) | 312.8 |
| Cpu2Outer8 | 153.1 (150.6–160.0) | 552.2 (545.2–557.4) | 444.3 (440.9–448.6) | 7.7 (6.1–9.5) | 310.3 |
| Cpu4Outer8 | 166.2 (160.1–170.7) | 404.4 (390.8–421.6) | 392.0 (386.9–401.3) | 10.5 (9.4–11.3) | 323.3 |
| Cpu8Outer8 | 182.6 (177.0–192.6) | 369.1 (361.3–372.8) | 405.0 (398.3–409.9) | 8.4 (6.0–10.7) | 329.0 |
| Adaptive | 158.1 (156.6–159.1) | 447.5 (434.4–461.5) | 440.2 (436.4–445.5) | 9.2 (8.3–10.5) | 311.0 |
| Feedback | 152.2 (149.4–153.6) | 431.8 (420.6–445.7) | 412.3 (390.4–435.8) | 8.0 (6.6–10.2) | 315.3 |

For each comparison subtract within block. Compute 95% percentile intervals over all 256 ordered resamples of four paired differences, taking the median of each sample. Against CPU 2/4, first paint differed by +2.3 ms [−6.5, +8.1] for Adaptive and −6.1 [−7.5, −1.3] for Feedback. Against CPU 8/8, grid completion took +78.3 [45.4, 131.9] and +68.0 [39.2, 102.9] ms respectively. Against CPU 4/8, the fastest median pinch, differences were +57.4 [0.8, 66.0] and +11.7 [−3.3, 50.1] ms.

The paired gap difference for Feedback versus Adaptive was +0.2 percentage points [−7.1, +3.4]. Against Standard it was +3.4 [−2.4, +6.4] for Feedback, +3.2 [3.0, 4.7] for Adaptive, +2.3 [−2.6, +7.1] for 8/8 and +4.2 [0.4, 7.4] for 4/8. Neither fastest reference established stable pacing. The grid differences exceed 10% of the fastest observed median. Four blocks leave substantial uncertainty. Keep the rollout gate open.

The [sustained Feedback run](motion/honor-soak-20261220.csv) used the same pre-review build. An initial attempt stopped on an injector failure. In the complete run, repeat two opposite 900 px swipes at y 840–810 with alternating initial direction and duration 70, 100, 130 or 160 ms, returning in 100 ms. Pinch before every tenth pair starting at pair one. Return to the original pose via singleTop without restarting the process. In 600.45 s the same foreground process completed 261 pairs and 27 pinches. All thermal readings were zero. VmHWM reached 351.6 MiB. The SurfaceFlinger windows overlap and must not be summed. After a three-second rest the layer timestamps stayed unchanged over two seconds. This checks presentation idle only. The run does not establish a memory plateau, recovery under thermal throttling or sustained performance after the review changes.

#### Post-review comparison

Repeat the same fixture after the shared pool, resource and upload changes at `7f0c072e`. Use the same isolated Android release harness, instrumented before removal of a redundant Kotlin safe call. The APK SHA-256 was `2afc069a1ba70244204a7ce883d5242b4fea9ed36ea6d92a69aea5c32cfb8b1f`. Compare modes only within each series. Thermal state must be zero and available memory over 2,000,000 KiB before launch.

All [24 starts](motion/honor-pressure-20261220.csv) used the same 15 keys and ended the pinch with 20 draws. The refresh period remained 16,666,666 ns. Report the same quartiles and paired median intervals as above.

| Mode | First ms | Grid ms | Pinch ms | Gaps % | Peak MiB |
| --- | ---: | ---: | ---: | ---: | ---: |
| Standard | 158.4 (151.8–163.9) | 549.3 (543.8–553.7) | 426.7 (422.7–430.3) | 1.6 (0.0–3.1) | 307.5 |
| Cpu2Outer4 | 152.8 (149.0–155.9) | 544.8 (525.3–564.8) | 436.9 (433.1–447.5) | 3.0 (2.9–3.8) | 312.3 |
| Cpu4Outer8 | 161.2 (156.5–165.5) | 409.4 (406.0–415.4) | 385.8 (372.4–408.9) | 3.5 (3.4–5.9) | 317.8 |
| Cpu8Outer8 | 188.3 (178.8–204.5) | 371.3 (359.6–384.6) | 389.0 (368.2–409.6) | 3.6 (3.3–4.4) | 328.7 |
| Adaptive | 154.5 (149.2–162.1) | 431.6 (427.6–439.5) | 409.0 (387.9–427.9) | 4.6 (2.3–6.4) | 312.1 |
| Feedback | 150.0 (149.1–155.8) | 429.1 (421.6–438.1) | 380.5 (373.2–392.5) | 6.8 (5.8–7.0) | 312.4 |

Against 2/4, first paint differed by −2.3 [−6.5, +30.1] ms for Adaptive and −0.5 [−9.1, +20.8] for Feedback. Against 8/8, grid completion took +61.7 [34.9, 91.9] and +55.9 [46.0, 72.9] ms respectively. Against 4/8, pinch differences were +16.8 [−49.5, +60.5] and −11.2 [−34.0, +14.6] ms.

The gaps difference against Standard was +3.1 [0.0, 3.5] percentage points for Adaptive, +3.8 [3.3, 6.9] for Feedback, +2.9 [−0.2, 3.1] for 2/4, +3.3 [0.3, 10.2] for 4/8 and +2.0 [−0.1, 6.5] for 8/8. Feedback versus Adaptive gave +2.1 [0.0, 3.9] points. The small sample and lack of an established stable fastest setting preclude promotion. Keep the approved startup default.

#### Honor label parity

After timing, launch the same scene twice under Adaptive, then Feedback and fixed 2/4. Wait 2.5 seconds after each launch. Compare raw RGBA from Android screencap excluding 120 px on each edge. Capture again after one second to check stability. On the timed build the two Adaptive starts differed in 264,535 of 18,547,200 bytes. The difference image showed labels. The stationary view inherited priorities from whichever partial set of tiles arrived first.

After freezing label priority for a camera pose, all four 2760 × 1680 crops matched byte for byte and remained unchanged on the second capture. The crop SHA-256 was `2f6f8ed1383f1a66556c5e1a84344e283f0e9a2d46fc8af2e7ac8dcc6821c7c9`. Discard a portrait capture and repeat fixed 2/4 in landscape. The test restored free rotation. This checks settled pixels for one view. Timing and the sustained run precede this label change.

#### Focused motion checks

Use JDK 21, `MIR_JNI_DIR` pointing to the host Mir JNI library directory and a booted iOS simulator. The Lab Android host run includes gesture, frame, layer and label checks. The normal profile also checks iOS graphics.

```sh
./gradlew --offline -p mir -Pmir.jniHostDir="$MIR_JNI_DIR" :mir-core:jvmTest --tests '*TileStream*Test' --console=plain --max-workers=3 --tests '*TileCapacityTest'
./gradlew --offline -p mir --console=plain --max-workers=3 :mir-core:iosSimulatorArm64Test --tests "*TileStream*Test" --tests "*TileCapacityTest"
./gradlew --offline --console=plain --max-workers=3 :core:map-engine:testAndroidHostTest \
    --tests '*MirSessionBridgeTest' \
    --tests '*MirLayerParityTest' \
    --tests '*MirBmapsParityTest' \
    --tests '*MirGestureTest' \
    --tests '*MapVectorNameTest' \
    --tests '*VectorLabStateTest' \
    --tests '*MapPresentationProfilerTest' \
    --tests '*MirTileFramesTest' \
    --tests '*TileSessionTest' -Pmir.lab=true :feature:viewer:testAndroidHostTest \
    --tests '*MirLabDiagnosticsTest'
./gradlew --offline --console=plain --max-workers=3 :core:map-engine:testAndroidHostTest \
    --tests '*VectorLabStateTest' \
    --tests '*MirTileFramesTest' \
    --tests '*MapPresentationProfilerTest' \
    --tests '*TileSessionTest' :core:map-engine:iosSimulatorArm64Test \
    --tests '*MirIosGraphicsTest' \
    --tests '*MirTileFramesTest' \
    --tests '*MapPresentationProfilerTest' \
    --tests '*MapVectorNameTest' \
    --tests '*MirSessionBridgeTest' \
    --tests '*MirLayerParityTest' \
    --tests '*MirBmapsParityTest' \
    --tests '*MirGestureTest' \
    --tests '*VectorLabStateTest' --continue
python3 -B scripts/check_mir_kdoc.py
```

## Track phase on Honor

[track_phase.cpp](graphics/track_phase.cpp) measures the CPU reference on a synthetic straight path of 100,001 points. Compile with Android NDK 28.2.13676358 `aarch64-linux-android30-clang++ -std=c++20 -O2 -static-libstdc++ -Imir/native/include -Imir/native/src benchmarks/mir/graphics/track_phase.cpp mir/native/src/camera/plane.cpp mir/native/src/camera/camera.cpp -o track_phase` and run the executable on the device.

One Honor ROD2-W09 run took 6.501 ms to simplify the measured path and 0.027 ms to project nine visible edges at 1920×1080. After ten warmup frames, 120 offset updates took 0.249 ms median and 0.338 ms P95 using nearest rank. The stroke was six pixels wide with a 20 px dash and 12 px gap. Timings exclude target clearing, texture upload, application work and presentation. Curved routes, camera movement, sustained load and end-to-end frame pacing remain unmeasured.

### Honor gradient replay

These historical results cover the single-texture gradient preview. The current [screen-width stroke](../../docs/9_MAP_ENGINE.md#track-gradient-preview) needs a separate baseline.

[Raw SurfaceFlinger samples](motion/honor-track-phase-20261220.csv) come from two separate cold starts of an isolated ARM64 release Lab on ROD2-W09. Use the bundled map, Track, paused object animation, the five-vertex route, Stress markers off, Split and Replay. Enable Distance gradient only for the second run. After three seconds request `dumpsys SurfaceFlinger --latency` for the primary SurfaceView BLAST layer. Both panes share the camera. The right pane draws a Canvas preview and has no separate timestamp series.

Each 127-row buffer also includes setup and idle time. For a descriptive comparison take successive differences of the actual presentation column after the final gap over one second. The plain line yielded 87 intervals over 1.746 s and the gradient yielded 88 over 1.730 s. Both had 16.631 ms median and nearest-rank P95 and three intervals above 25 ms. The longest gaps were 282.730 and 249.468 ms respectively. The windows are short and lack input timestamps. These gaps need attribution before drawing conclusions about smoothness, dropped frames or gradient overhead.

### Honor screen strokes

[Valid presentation samples](motion/honor-screen-strokes-20261221.csv) cover one isolated ARM64 release Lab session at f2a3fd0d on Honor ROD2-W09. Use Blue Marble, Track, one GPU pane, the initial camera, adaptive detail and an animated cursor without stress pins. Capture the following modes in order, waiting five seconds after each change. Read SurfaceFlinger latency for the BLAST SurfaceView, excluding zero and pending timestamps. Compute successive differences of actual presentations within each mode.

| Mode | Input vertices | Style | Intervals | Median ms | P95 ms | Above 25 ms |
| --- | ---: | --- | ---: | ---: | ---: | ---: |
| dashed | 1,000,000 | Moving gradient dashes | 125 | 16.631 | 16.631 | 0 |
| ramp | 1,000,000 | Continuous gradient | 125 | 16.631 | 16.631 | 0 |
| solid | 1,000,000 | Yellow | 125 | 16.631 | 16.631 | 0 |
| original | 5 | Yellow | 125 | 16.631 | 16.631 | 0 |

These short windows cover about two seconds each at a fixed camera. They exclude preparation and do not measure gesture latency, sustained frame pacing, or saved activities. Split captures showed the gradient dashes and cursor in corresponding positions on GPU and Canvas. A separate zoom check before the final activity clock fix showed 1,875 clipped chords at overview and 1,687 after zoom. Requesting exact detail exceeded the budget and triggered the labeled adaptive retry.

## Composition on Honor

On 2026-12-21 the ARM64 release build of the [composition preview](../../docs/9_MAP_ENGINE.md#composition-preview) ran on ROD2-W09 at 3000 × 1920. Use Blue Marble, Map only and two maps. Capture the display with ADB in landscape. For this layout the 240 × 240 patches begin at (630, 1032) and (2130, 1032). Compare corresponding RGB bytes from the same screenshot, excluding the surrounding map.

Before and after a swipe the mean absolute difference was 0.101 byte and the maximum was 2. Of 172,800 channels, 155,464 matched, 17,204 differed by one and 132 by two. During camera replay six primary patches collected at roughly eight-second intervals matched the original primary patch byte for byte. Six process PSS samples ranged from 330,716 to 345,736 KiB. These are whole-process readings. The separate standard benchmark switches off composition during its workloads. Neither run establishes a memory-pressure limit or physical iPhone performance. The replay preceded the guard for exhausted preview budgets. A fresh capture after the final update matched both original patches byte for byte.

For the [effects menu](../../docs/9_MAP_ENGINE.md#composition-preview), the same device, viewport and crop gave the following RGB differences. Each row compares 172,800 channel values at rest.

| Mode | Mean absolute difference | Maximum |
| --- | ---: | ---: |
| GPU glow vs CPU decoration | 0.203 | 3 |
| Shared heatmap texture | 0.164 | 2 |
| Relief at initial light | 0.054 | 1 |
| Relief after dragging the light | 0.059 | 2 |

The divider moved horizontally and the magnifying lens followed its ring across the primary pane. Captures used the same Blue Marble source with a tint. This measures neither independent provider alignment nor performance with live DEM reads. These captures preceded the accepted-handle and tile refinement fixes.

For the Canvas zoom regression, start the same two panes in Relief and reset the camera. Record 12 seconds at 1500 × 960 using Android screenrecord with H.264 at 16 Mbit/s. Tap zoom in six times, zoom out six times and zoom in six times again, with one second between sequences. Both recordings contained 74 encoded frames. Before the fix, frame 33 (zero-based) showed most of the Canvas pane missing while the GPU pane still showed the map. After including the backdrop and outgoing tiles, the same large unilateral gap did not recur. Frame 34 still showed uncovered edges in both panes during zoom-out. These recordings sample compositor output and cannot establish that every displayed frame was captured.

## Stage 9 perspective checks

The ARM64 Android 36.1 Medium Tablet emulator ran the release Lab profile with bgfx Vulkan at 2560 × 1600. The image source was the bundled Blue Marble scene in Map only mode. Reset the camera, choose Perspective, drag the pitch slider fully left, then switch to Effects off without moving the camera. The two raw RGBA captures differed in the toolbar. All bytes from row 336 through the bottom matched. The SHA-256 for rows 360 through 1459 inclusive was `a6d2f4f18c1c9d1a084ccd59c1f0710375d088d4d6a6d0432e765d08b3a3b4c1` in both captures.

Buildings showed lit roofs and shaded walls before and after a zoom and pan at 42 and 52 degrees. Flyover showed a continuous orange ribbon at 42 degrees. Replay followed the route and a swipe interrupted playback. These checks cover a synthetic scene. Real elevation data and owner acceptance remain open.

### Maven and composite on Honor

On 2026-12-23 the [Bmaps consumer](../../docs/9_MAP_ENGINE.md#bmaps-with-maven-artifacts) at `ab0d7a75` ran with the composite and the [locally signed candidate](../../docs/5_IMPLEMENTATION_PLAN.md#android-renderer-handoff) from `447bcdd4`. Both used the same R8 release settings, ARM64, bgfx and one Mir Lab pane. A temporary Gradle init script set the application IDs to `bes.max.bmaps.honorcomposite` and `bes.max.bmaps.honormaven` so neither replaced the installed app. Build `:androidApp:assembleRelease` with `-Pmir.lab=true -Pandroid.injected.build.abi=arm64-v8a -Pandroid.injected.testOnly=false`. Only the second build used the repository and candidate properties. Both APK signatures verified. Installed APK hashes matched their build outputs. The DEX, six other native libraries and both local MIR2 scenes matched byte for byte. The Maven APK contained the exact ARM64 library from the candidate AAR.

The [measurements](motion/honor-maven-20261223.json) include artifact and local scene fingerprints, RGB hashes and consecutive presentation intervals. The optional [field inputs](../../docs/9_MAP_ENGINE.md#innsbruck-field-scene) stay outside Git. The ROD2-W09 ran Android 16 in landscape at 3000 × 1920, 400 dpi. For each trial start a fresh process, open Innsbruck, leave pitch at 42° and sun at 315°, choose Flyover, wait at least 3.5 seconds and press Replay once. The scene uses nine z14 vector parents, a 49 × 49 terrain grid and 256 route points. The separate calibration flight is excluded. The profile order was composite, Maven, Maven, composite, then the reverse assignment.

Select the current map SurfaceView BLAST layer from `dumpsys SurfaceFlinger --list`. Sample `--latency` for that layer immediately before Replay and 32 more times with 560 ms sleeps. Use column two. Discard zero, pending and pre-tap timestamps. Require the same layer and overlapping snapshots. Sort unique timestamps within each flight. Compute nearest-rank percentiles across all within-flight intervals per profile. Divide total intervals by their summed duration for the presentation rate. Read process PSS after polling and before taking a screenshot. All reported refresh periods were 16,666,666 ns.

| Profile | Presentations | Presentations/s (pooled) | Range by flight | p50 / p95 / p99 / max (ms) | Intervals over 25 ms | Median PSS (MiB) |
| --- | ---: | ---: | ---: | --- | ---: | ---: |
| Composite | 3,654 | 57.27 | 56.93–57.55 | 16.63 / 16.63 / 33.26 / 49.89 | 163 / 3,650 (4.47%) | 336.1 |
| Maven | 3,688 | 57.76 | 57.55–58.00 | 16.63 / 16.63 / 33.26 / 49.89 | 138 / 3,684 (3.75%) | 322.2 |

Composite had 144 intervals near 33 ms and 19 near 50 ms. Maven had 125 and 13. One composite flight reached 33.26 ms p95. All others reached 16.63 ms. Adjacent active samples shared at least 26 timestamps. Battery temperature was 25.0 °C at each boundary and thermal status after each flight was zero. Process PSS ranges overlapped (319.7–342.1 and 321.8–343.5 MiB respectively). Four short runs per profile on one device show no observed slowdown from Maven in this workload. They cannot establish a speedup, a memory saving, input latency or sustained performance.

**Settled images.** In a separate pass, take two lossless screenshots per pose and profile, after waiting at least 3.2 seconds and then another second. For Innsbruck capture Terrain at reset, Terrain after two zoom-in taps, then Effects off at that zoom. Switch to San Francisco (one z14 tile) and capture Terrain and Buildings. Decode each PNG with FFmpeg using `-vf crop=2880:1060:60:640 -pix_fmt rgb24 -f rawvideo` to omit the controls. For each pose all four crops matched byte for byte, including visible labels and POI icons. The five poses produced distinct hashes. The eight post-flight crops also matched one another, including the route. No images were captured during the timed flights. This comparison cannot detect a shared rendering error or differences during transitions.

**Offline viewer.** At Bmaps `6def1001` repeat the release build above with `-Pmir.lab=false`. The two installed APKs matched the build outputs. The Maven APK's ARM64 `libmir.so` matched the candidate AAR (SHA-256 `3dfab528a6104d6ef497f313ef77c1a1e434859ef0e2280800d90205b5028de6`). Use Add map → Import map file in each empty library.

* Repack the nine Innsbruck z14 PBFs as TMS MBTiles with the bounds inset by 0.001 tile on each edge. Neither profile imported the file. With JNI loaded, [VectorPackageV1](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorPackageV1.kt) returned `INVALID` from `inspect` and true from `acceptsDense` for every original payload. The [standalone import contract](../../docs/19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset) uses the former. The Lab result does not establish standalone vector import.
* Repack the 341 original [Blue Marble JPEGs](../../feature/viewer/src/mirLab/composeResources/files/lab/credits.txt) from `world.bin` in level and XYZ row order, storing row `(1 << z) - 1 - y` at z0–4. Declare `format=jpg`, `scheme=tms` and bounds `-179.99,-85.05,179.99,85.05`. Both profiles imported the same file and reported Ready offline.

Start one fresh process per profile. Open the raster from the library, capture the map, tap Zoom in twice 1.2 seconds apart and capture again. Repeat `adb shell input swipe 1200 940 1760 940 650` and its reverse four times, wait two seconds and capture. Zoom out twice and return to the library. Check the PID and SurfaceView list, then sample `adb shell dumpsys meminfo`. Compare RGB24 crops with FFmpeg using `crop=2400:1300:300:300`.

The [ten cycles](motion/honor-viewer-20261223.json) ran composite first (five in 181.4 s), then Maven (five in 181.6 s). Each process kept its PID. Each opening created a fresh map surface that disappeared on return. All ten opening crops matched, as did all ten zoomed crops. Final swipe positions varied within each profile, so use the [timed replay](../../docs/23_CI_CD.md#android-gesture-replay) for gesture parity. Library PSS ranged from 193,471 to 203,311 KiB for composite and 192,654 to 202,093 KiB for Maven. The cycle durations include waits and screenshot capture. This short navigation check cannot establish sustained memory stability or frame pacing.

#### Public release on Honor

On 2026-12-24 Bmaps `50026ac5` repeated the [same Honor protocol](#maven-and-composite-on-honor) with `-Pbmaps.mirMode=composite` and `-Pbmaps.mirMode=published`. [Raw intervals, crop hashes and APK fingerprints](motion/honor-central-20261224.json) cover the eight primary flights in the original order. Both installed APKs matched the build outputs. The Lab DEX, other native libraries and scenes matched between profiles. The published ARM64 renderer matched Central. The first calibration used the whole SurfaceFlinger listing line and returned no times. All measured flights used the layer name through its numeric ID. Consecutive samples overlapped by at least nine presentations.

| Profile | Presentations | Presentations/s | p50 / p95 / p99 / max (ms) | Intervals over 25 ms | Median PSS (MiB) |
| --- | ---: | ---: | --- | ---: | ---: |
| Composite | 3,666 | 57.43 | 16.63 / 16.63 / 33.26 / 49.89 | 162 / 3,662 | 327.4 |
| Central | 3,672 | 57.49 | 16.63 / 16.63 / 33.26 / 182.94 | 145 / 3,668 | 339.5 |

The last public flight contained the only interval over 50 ms, between presentations 67 and 68. The pooled rates lie within the earlier flight ranges. Four runs per profile cannot establish a memory or speed advantage. Two additional flights in published then composite order reached 57.24 and 58.12 presentations/s with maxima of 49.89 ms each. All ten final route crops reproduced the M79 hash. The isolated stall remains unexplained.

Innsbruck at reset and San Francisco terrain matched M79. The first San Francisco menu tap selected Relief. Selecting Buildings by label reproduced the reference in both profiles. With 1.2 seconds between zoom taps, the published Innsbruck terrain crop differed from the composite at 16,880 of 3,052,800 pixels. With effects off, 1,506 pixels differed by at most two channel levels. Each pair of captures within one profile was stable. Reversing the order and allowing 3.6 seconds between taps reproduced both M79 hashes in both profiles. The two missing combinations completed the comparison. With 1.2 seconds and published first, the reference and alternate crops traded places between profiles, including the terrain hash. With 3.6 seconds and composite first, the published crops matched the reference. Composite produced a third terrain hash and the same alternate flat crop. Both builds can reach different settled images. Neither the pause nor the dependency source alone explains the variation.

With `-Pmir.lab=false`, both installed release APKs matched their local hashes. Their DEX and non-Mir native entries matched each other. The published renderer matched Central. Neither library added the repacked nine-tile Innsbruck vector fixture. Both imported the 341-tile Blue Marble raster and reported Ready offline. Each profile retained its PID through five viewer cycles with one map surface on entry and none after leaving. The ten initial and ten zoomed crops reproduced the M79 viewer hashes. Final swipe crops varied within each profile. Library PSS ranged from 184.5 to 189.1 MiB for composite and 145.1 to 193.4 MiB for published. These short runs do not establish a memory trend.

### Innsbruck on Honor

#### Vector source and screen overlays

On Honor ROD2-W09 at 3000 × 1920, one ARM64 release Lab pane ran the [MIR2 vector example](../../docs/9_MAP_ENGINE.md#innsbruck-field-scene) with the nine original z14 parents, terrain, route, labels and POIs. Each 16-second flight started at reset scale, pitch 55° and sun 315°. Poll the BLAST SurfaceView presentation timestamps every 620 ms, discard timestamps from before Replay and deduplicate the samples. The intervals cover the entire flight. These short trials do not measure input latency or sustained load.

| Revision | Trial | Presentations | p50 / p95 / p99 (ms) | Maximum (ms) | Intervals over 25 ms |
| --- | --- | ---: | --- | ---: | ---: |
| `de0d26d6` | First | 780 | 16.63 / 33.26 / 33.26 | 49.89 | 183 |
| `de0d26d6` | Repeat | 817 | 16.63 / 33.26 / 33.26 | 33.26 | 147 |
| `2ceb589b` | First | 927 | 16.63 / 16.63 / 33.26 | 182.94 | 24 |
| `2ceb589b` | Repeat | 937 | 16.63 / 16.63 / 33.26 | 49.89 | 26 |
| `2ceb589b` | Third | 923 | 16.63 / 16.63 / 33.26 | 49.89 | 36 |

Reusing POI order reduced long intervals. The 182.94 ms gap at 2.15 s remains unexplained. Thermal status was 0 after each run. PSS after the three flights at `2ceb589b` ranged from 311,215 to 363,362 KiB.

With the standard POI catalog, **Other** off and the same replay procedure, the following trials compared individual icon order with [draws grouped by texture](../../mir/README.md#vector-tile-decoding).

| Revision | Trial | Presentations | p50 / p95 / p99 (ms) | Maximum (ms) | Intervals over 25 ms |
| --- | --- | ---: | --- | ---: | ---: |
| `ce60caae` | First | 920 | 16.63 / 16.63 / 33.26 | 49.89 | 42 |
| `ce60caae` | Repeat | 917 | 16.63 / 33.26 / 33.26 | 49.89 | 46 |
| `ce60caae` | Third | 913 | 16.63 / 33.26 / 33.26 | 33.27 | 49 |
| `7f8544bd` | First | 920 | 16.63 / 16.63 / 33.26 | 33.26 | 41 |
| `7f8544bd` | Repeat | 921 | 16.63 / 16.63 / 33.26 | 49.89 | 38 |
| `7f8544bd` | Third | 931 | 16.63 / 16.63 / 33.26 | 49.89 | 31 |

All six thermal readings were 0. Grouped trials recorded fewer long intervals than the initial catalog trials. The earlier `2ceb589b` workload used different artwork and visibility. Its median count was 26 against 38 with the grouped catalog. These sequential trials cannot establish performance parity. At 42° in Buildings, tapping Inn Cafe returned source ID 24264154071 before and after grouping. Separate launches differed in label placement. The **Other** toggle restored and hid neutral dots at `ce60caae`.

For brightness, set pitch to 1°, zoom in once and pan horizontally 800 px each way in 2.15 and 1.8 seconds. Record H.264 at 1500 × 960 and 18 Mbps. Crop the central 1200 × 540 region at (150,300), downsample to 300 × 135 and compare mean 8-bit grayscale between consecutive frames. The largest jump was 45.74 before the terrain submission fixes, 0.29 in a flat control and 0.20 at `2ceb589b`. This measures whole-frame flashes. Individual icons may still change at label collisions, coverage boundaries or changes to the candidate set.

#### Earlier fixed textures

On Honor ROD2-W09 at `003b0f19`, an isolated ARM64 release Lab APK ran the [Innsbruck scene](../../docs/9_MAP_ENGINE.md#innsbruck-field-scene) at 3000 × 1920 in one pane. The local 2,150,249-byte packet contained nine 384 px textures (5.06 MiB decoded RGBA), 6,996 building triangles and 256 route points. The 4,979 m mosaic had 563.83–1,416.05 m source elevations and zero repaired pixels. The 2.41 km route used a trimmed segment of [public OSM trackpoints](https://www.openstreetmap.org/copyright) from page zero within 11.382–11.408° E and 47.260–47.275° N. This feed changes over time.

Use the SurfaceFlinger procedure below. One warm 16-second replay per pitch, sun at 315°. Flyover includes terrain and a depth-tested ribbon. Buildings run separately.

| Pitch | Presentations | p50 / p95 / p99 (ms) | Maximum (ms) | Intervals over 25 ms |
| --- | ---: | --- | ---: | ---: |
| 0° | 962 | 16.63 / 16.63 / 16.63 | 33.26 | 1 |
| 55° | 960 | 16.63 / 16.63 / 16.63 | 33.26 | 4 |

After the 55° run, Android reported 263,254 KiB PSS and thermal status 0. A swipe interrupted a third flight and two latency dumps a second apart matched. Perspective at zero pitch matched Effects off in RGB from row 470 down. At a fixed pitch, changing the terrain light changed the map pixels. Screenshots showed visible courtyards, shaded walls and a continuous route. The source boundary becomes visible at high pitch and the fixed texture resolution softens detail at high zoom. These short checks do not measure input latency, sustained load, live streaming or physical iPhone performance.

### Honor overlay checks

Stage 9.1, runtime snapshot `fcce9f53`, Honor ROD2-W09, 3000 × 1920 landscape. Use the ARM64 Mir Lab release with Innsbruck City. After setting pitch, wait 1.2 s. Alternate six 520 ms swipes from (1880, 1170) to (1100, 1170) and back with 650 ms pauses. Read the focused SurfaceView with `dumpsys SurfaceFlinger --latency` before and after each swipe. Take unique valid presentation times in column two that appeared during the command. Measure consecutive differences within each sample, excluding gaps between commands.

| Pitch | Intervals | Median ms | p95 ms | Maximum ms |
| --- | ---: | ---: | ---: | ---: |
| 55° | 178 | 16.63 | 16.63 | 16.63 |
| 0° | 180 | 16.63 | 16.63 | 33.26 |

The sampled views before and after panning showed no obvious empty swaths. A separate 42° snapshot and a school selection at 55° on the earlier build were visual checks. These short samples cover part of each gesture. They establish neither an improvement over the previous build nor input latency, completeness of POI coverage or sustained performance.

After the package refactor and canvas fallback fix (`3634e15f`), repeat the same gestures on Innsbruck City with buildings enabled. Zoom in twice from the overview to make POIs visible. The starting center differed from the first run.

| Pitch | Intervals | Median ms | p95 ms | Maximum ms |
| --- | ---: | ---: | ---: | ---: |
| 55° | 180 | 16.63 | 16.63 | 33.26 |
| 0° | 179 | 16.63 | 16.63 | 33.26 |

The detailed views showed buildings, labels and icons without obvious gaps in the sampled images. Tapping the medical icon at 55° opened the doctors POI. The overview with POIs hidden reached the movement bounds during swipes and is excluded from this table.

### Honor perspective checks

On ROD2-W09 at `e323a787`, the ARM64 release Lab profile ran the bundled Blue Marble scene in one pane at 3000 × 1920. At zero pitch, raw RGBA screenshots from row 440 to the bottom matched Effects off byte for byte. Buildings showed lit roofs and shaded walls at 55 degrees. A swipe interrupted a fourth flyover and the last presentation timestamp stayed fixed for the next second.

For each 16-second Flyover replay, sample SurfaceFlinger latency for the map SurfaceView BLAST layer about every 650 ms. Remove pre-run, zero, pending and duplicate actual presentation timestamps. Use consecutive intervals and nearest-rank percentiles. Android reported a 16.67 ms refresh period.

| Pitch | Presentations | p50 / p95 / p99 (ms) | Maximum (ms) | Intervals over 25 ms |
| --- | ---: | --- | ---: | ---: |
| 43° | 961 | 16.63 / 16.63 / 16.63 | 33.26 | 3 |
| 55° | 963 | 16.63 / 16.63 / 16.63 | 33.26 | 1 |
| 55° | 963 | 16.63 / 16.63 / 16.63 | 33.26 | 1 |

A separate terrain exercise repeated four cycles of two zoom-in taps, a pan, a tilt decrease, the reverse pan, a return to 55 degrees and two zoom-out taps. Process PSS rose from 250 to 288 MiB. The three subsequent flights ended at 301, 297 and 293 MiB. Thermal status was zero at each checkpoint. These short runs establish neither sustained memory stability nor input latency.

In a separate three-cycle recording (1500 × 960 at 7 Mbit/s), all 203 encoded frames retained bright map content in the central 1440 × 580 crop at (30, 260). Minimum per-frame peak luma was 207. The recording cannot exclude a missed frame or a partial gap. At minimum zoom and 55 degrees the original background quad tilted with the raster and exposed the blue bgfx clear color. The subsequent fix uses the theme color for the viewport clear and excludes the background from the mesh.

After the fix, the isolated ARM64 release on ROD2-W09 showed a uniform background outside the finite map at minimum zoom and 55 degrees in the terrain preview. Injected two-pointer swipes changed the plane pitch from 0 to 55 degrees and back. A pinch increased scale at zero pitch. The ordinary viewer used a local MBTiles copy of the bundled Blue Marble tiles. The two-finger immersive gesture worked with tilt disabled. With tilt enabled, two fingers changed the angle and successive three-finger downward swipes hid and restored controls in both the viewer and Lab. The Honor control center intercepted upward three-finger swipes. The viewer preference survived an APK update and disabling it returned the map to zero pitch. These are functional checks of injected touch sequences.

**Tilt detail comparison.** On Honor ROD2-W09 at 3000 × 1920, install the isolated ARM64 release, open Blue Marble in the single raster-only pane and reset the camera. Capture the flat scene, then select Perspective at 55 degrees. Capture again after one zoom-in and after zooming back. Wait three seconds per capture. Compare the RGB rectangle 3000 × 1220 at (0, 500) to exclude the status bar and controls. The flat pixels matched the control at `140166ff`. The refined tilted frame was identical after zooming back.

For the tilted frame, measure the RMS magnitude of one-pixel forward differences in 8-bit grayscale, excluding the last row and column of each crop. This indicates local contrast at a fixed pose. It does not measure source accuracy, aliasing or smoothness.

| Crop at 55 degrees | Control | Adaptive detail |
| --- | ---: | ---: |
| 1200 × 200 at (900, 650) | 19.675 | 23.819 |
| 1800 × 250 at (600, 910) | 6.591 | 9.998 |
| 2300 × 400 at (350, 1240) | 2.684 | 6.764 |

A single process PSS sample after the zoom round trip increased from 256 to 303 MiB. The existing page and upload caps still apply. More of the page budget is used at high pitch. In a separate five-cycle check on the final build, PSS started at 293 MiB, reached 305, 310, 313, 311 and 314 MiB after successive zoom round trips, then fell to 290 MiB. Thermal status remained zero. The initial and final tilted crops matched each other and the adaptive comparison. These local raster measurements do not establish online traffic or sustained memory use.

**Online tilt probe.** On Honor ROD2-W09 at `6e705248`, an isolated ARM64 release enabled the existing tilt gesture in the online constructor by passing `tiltEnabled = true` to `MapView`. The shipped constructor stays flat. Open OSM WorldStreetMap, zoom in three steps from the world view, swipe up with two fingers, pan, zoom in twice and zoom back out. Repeat with OpenFreeMap Vector in High detail and switch to Night while tilted. Both providers returned live tiles. The inspected settled frames showed continuous coverage over the selected area. Raster labels stretched with the ground, while vector labels stayed upright. These screenshots do not measure traffic, transient gaps or frame pacing.
