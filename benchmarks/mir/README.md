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
