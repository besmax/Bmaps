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

Record the following in one device shell, substituting the current layer. Save the two uptime readings in metadata as inclusive bounds in nanoseconds. Retain the remaining lines as latency.txt. The emulator stayed awake. Validate clock alignment separately on real devices. A preliminary run retained stale timestamps despite clearing the layer.

```sh
dumpsys SurfaceFlinger --latency-clear "$layer"
cat /proc/uptime
input swipe 990 1350 290 1350 1400
sleep 0.6
cat /proc/uptime
dumpsys SurfaceFlinger --latency "$layer"
```

Save the TOTAL PSS summary from `adb shell dumpsys meminfo bes.max.bmaps` and the PNG from `adb exec-out screencap -p`. From the repository root, set `run` to a new capture directory containing these inputs. Use the actual installed APK for hashing.

```sh
python3 -B scripts/mir_baseline.py --metadata "$run/metadata.json" --scenario fixture-pan --latency "$run/latency.txt" --meminfo "$run/meminfo.txt" --screenshot "$run/fixture.png" --apk androidApp/build/intermediates/apk/debug/androidApp-debug.apk --output-dir "$run"
```

Run `python3 -B -m unittest discover -s scripts -p 'test_mir_baseline.py'` to verify filtering, capture encoding, percentile calculations and unavailable evidence handling.
