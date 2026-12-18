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
