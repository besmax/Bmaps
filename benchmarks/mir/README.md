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
