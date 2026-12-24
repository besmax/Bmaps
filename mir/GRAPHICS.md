# Mir graphics

For mobile raster builds without a cached host compiler, CMake verifies the checked-in shader inputs and binaries before embedding them. An explicit `MIR_SHADERC` must resolve to the pinned compiler. Regenerate and verify all backends together when shader inputs change.

## Pinned inputs

[The lock file](deps/bgfx.lock.json) records the source revisions and SHA-256 digests of the bgfx.cmake integration and the three source archives it selects. The build uses CMake and Ninja from the host, Android NDK Clang for Android and Xcode Clang for Apple targets. It does not run prebuilt binaries from the source archives. The portable core and JVM fixtures remain usable without the archives.

Prepare the cache from the Mir directory before configuring graphics. The default cache lives in `build/deps`. To keep it across clean builds, set `MIR_DEPS_DIR` to an absolute path for both preparation and build commands. Download once on a connected host or copy the named archives into the cache.

```sh
export MIR_DEPS_DIR="${MIR_DEPS_DIR:-$PWD/build/deps}"
mkdir -p "$MIR_DEPS_DIR"
python3 - <<'PY'
import json, os, pathlib, subprocess
cache = pathlib.Path(os.environ["MIR_DEPS_DIR"])
for entry in json.loads(pathlib.Path("deps/bgfx.lock.json").read_text())["archives"]:
    url = f"https://codeload.github.com/{entry['repository']}/tar.gz/{entry['revision']}"
    target = cache / entry["filename"]
    if not target.exists():
        subprocess.run(["curl", "-fsSL", "--retry", "2", url, "-o", target], check=True)
PY
python3 -B verification/prepare_bgfx.py
python3 -B verification/test_bgfx_dependencies.py --archives "$MIR_DEPS_DIR"
```

Preparation verifies the archived sources, revision agreement and [bundled notices](sample-assets/third-party/bgfx) before publishing the local tree. Keep the extracted tree read-only in use. When changing a pin, prepare a fresh cache and rebuild the native targets. CMake does not fetch missing sources. Configure with `-DMIR_BGFX=ON` to enable the bgfx target alone.

The Android build disables the optional bx child-process implementation. It calls a function introduced in API 34, outside Mir's API 29 floor. Mir uses no child process creation through bx.

Android bgfx builds disable debug object naming. The API 35 x86_64 emulator's ranchu driver aborted in `vk_common_SetDebugUtilsObjectNameEXT` during swapchain creation. Vulkan selection, validation and debug annotations retain their existing settings.

The initial host checks used Android SDK CMake 3.22.1-g37088a8, Ninja 1.10.2 and AppleClang 21.0.0.21000401. The Android sample assets and iOS sample bundle include `third-party/bgfx/`. In addition to the upstream projects, the notice inventory includes ASTC Encoder, miniz, Metal-cpp, RenderDoc, Khronos DirectX headers, Dawn and WebGPU headers.

## Clear-only lifecycle probe

Prepare the cache first. Use the [mobile sample builds](MOBILE.md) with both mobile and sample flags enabled. Android x86 uses the scalar ASTC encoder path because the pinned SSE path references a 64-bit POPCNT intrinsic. The mobile sample links a single-threaded bgfx build. The probe preserves the default bgfx initialization formats on every swapchain. A plain swapchain descriptor carries an unspecified color format that Metal can reject.

Run each Android debug probe from a fresh launch. Inspect the MirProbe log for the backend, each operation's status and the frame counts. The probe runs in its own application process. Repeat with gles in place of vulkan and with replace or reinit in place of surfaces.

```sh
adb shell am start -S -W -n bes.max.mir.sample/.MainActivity --es m19 vulkan-surfaces
adb logcat -d -s MirProbe:I
xcrun simctl launch --console --terminate-running-process "$SIMULATOR_UDID" bes.max.mir.sample m19
```

The Metal probe starts, replaces the primary layer, adds a secondary layer and restarts. On either platform replacement shuts down the old renderer before initialization on the new window. This probe cannot preserve a second view across replacement. Successful frame calls alone do not prove presentation.

Only on disposable instances, use Android `gles-loss` or append `m19-loss` to the simulator command. The device-loss callback deliberately aborts. A subsequent probe must return status 4 before graphics initialization. Inspect `mir-probe.init` and `mir-probe.fatal` in the sample's files directory on Android or Library on iOS. Only the latter should remain nonempty after this fault. Discard the disposable instance after verification.

For macOS host lifecycle checks, run both native configurations from the repository root. Android keeps the diagnostic activity debug-only. The sample iOS framework links a Release native archive.

```sh
for mode in Debug Release; do
    out="mir/build/probe-$mode"
    cmake -S mir -B "$out" -G Ninja -DCMAKE_BUILD_TYPE="$mode" -DMIR_BGFX_PROBE=ON -DBUILD_TESTING=ON
    cmake --build "$out" --target mir_probe_test mir_metal_probe_test --parallel 3
    ctest --test-dir "$out" -R '^mir_(metal_)?probe_test$' --output-on-failure
done
```

## Offline shaders

Build the host compiler once from the same prepared sources. The recorded macOS arm64 compiler is shaderc 1.19.176. CMake pins the executable digest, checks its version and tracks changes to the compiler, the stage and varying sources, and the shared bgfx include. A new host toolchain may produce a different binary. Verify its provenance and review a new digest before configuring the target. Run these commands from Mir.

```sh
cache="${MIR_DEPS_DIR:-$PWD/build/deps}"
src="$cache/bgfx-src"
cmake -S "$src/bgfx.cmake" -B "$cache/tools" -G Ninja -DCMAKE_BUILD_TYPE=Release \
    '-DCMAKE_C_FLAGS_RELEASE=-O1 -g0 -DNDEBUG' '-DCMAKE_CXX_FLAGS_RELEASE=-O1 -g0 -DNDEBUG' \
    -DBGFX_DIR="$src/bgfx" -DBIMG_DIR="$src/bimg" -DBX_DIR="$src/bx" \
    -DBGFX_BUILD_EXAMPLES=OFF -DBGFX_BUILD_TESTS=OFF -DBGFX_INSTALL=OFF \
    -DBGFX_CUSTOM_TARGETS=OFF -DBGFX_BUILD_TOOLS_BIN2C=OFF -DBGFX_BUILD_TOOLS_GEOMETRY=OFF \
    -DBGFX_BUILD_TOOLS_TEXTURE=OFF -DBGFX_CONFIG_VIDEO=OFF -DFETCHCONTENT_FULLY_DISCONNECTED=ON
cmake --build "$cache/tools" --target shaderc --parallel 3
mkdir -p "$cache/host"
cp "$cache/tools/cmake/bgfx/shaderc" "$cache/host/shaderc"
shasum -a 256 "$cache/host/shaderc"
MIR_M20_SHADERC="$cache/host/shaderc" MIR_M20_BGFX_INCLUDE="$src/bgfx/src" \
    python3 -B -m unittest discover -s verification -p 'test_bgfx_shader*.py' -v
```

The [fixture program](native/shaders) shares vertex, varying and fragment definitions. The Android profiles are spirv10-10 and 300_es. Metal uses ios metal20-11. The generated library embeds all six v14 containers as immutable byte spans. Metal payloads contain MSL source. Offline generation alone cannot establish that the device accepts the pipeline.

After building the [samples](MOBILE.md#surface-probes), compare each packaged binary with the host-generated variants.

```sh
cmake -S . -B build/shader-check -G Ninja -DMIR_BGFX_PROBE=ON
cmake --build build/shader-check --target mir_bgfx_shaders
variants=build/shader-check/native/shaders/variants
python3 -B verification/check_packaged_shaders.py "$variants" android-sample/build/outputs/apk/debug/android-sample-debug.apk
python3 -B verification/check_packaged_shaders.py "$variants" build/iosSimulatorArm64/MirProbe.app/MirProbe
```

## Direct graphics shaders

The direct path uses Vulkan 1.0 SPIR-V as the source of binding metadata. On the macOS host, prepare the pinned archive tree as above and install Android NDK 28.2.13676358. The generator verifies the Darwin shader tools and SPIRV-Cross source digests. It builds the translator from the offline dependency cache. The translated sources target GLES 3.0 and iOS MSL 2.1. No bgfx runtime is needed to use these outputs.

From the Mir directory run the following checks.

```sh
python3 -B -m unittest discover -s verification -p test_direct_shaders.py
python3 -B verification/direct_shaders.py
clang++ -std=c++20 -Ibuild/direct -Inative/include/mir native/tests/graphics/direct/direct_bindings_test.cpp -o build/direct/check-bindings
build/direct/check-bindings
```

The generated files in `build/direct` include validated binaries, reflection JSON, GLSL ES, Metal source and `direct_slots.hpp`. The two stages share descriptor set zero. Reserve the reflected camera buffer slot when assigning Metal vertex buffer indices. The camera block is a single column-major 4×4 matrix. The host supplies the correct clip transform for each API. Use normalized unsigned bytes for vertex color. Run `mir::direct::bindLinkedGles` after linking each program, with an active GLES context. Reject the program if binding fails. The helper leaves that program current on success. Metal entry points are `mir_vert` and `mir_frag`. Compile both sources with the Metal toolchain and compare pipeline reflection on device before accepting Metal parity.

## Android Vulkan comparison

In a Mir Lab build add `-Pmir.driver=bgfx` to force bgfx Vulkan or `-Pmir.driver=direct -Pmir.direct=true` to force Direct Vulkan. Generate the direct shaders before configuring Direct. These are process-wide build choices. Omitting the driver preserves normal selection and fallback. Check `MirGraphics` for the expected implementation, Vulkan and status 0. No production default changes.

Direct reads the same ordered premultiplied RGBA quads and atlas bit mask as bgfx. It batches adjacent equal slots, clips in physical pixels after rotation and updates textures through a coherent 8 MiB staging buffer. It retains up to 128 MiB of CPU texture copies for resize replay in addition to the GPU textures. Replay drains staging in batches without presenting partial content. The Bmaps adapter still owns one Mir surface.

### Short Honor comparison

Use matched optimized arm64 builds. Open Single Mir at the same Blue Marble camera, verify the same portrait viewport, 1,000 objects, animated Hybrid, automatic LOD, clustering off and 294 accepted markers. The fixed swipe coordinates require the Honor portrait layout. Verify layout and camera with screenshots before each run. The script checks the focused app, active Vulkan startup in its log, layer identity, overlapping presentation polls and refresh period. It performs one warmup pair and five measured pairs. Run the respective capture command with each build open, then compare the two local files.

```sh
python3 -B mir/verification/compare_vulkan.py capture bgfx.json --serial "$ANDROID_SERIAL" --package "$ANDROID_PACKAGE" --scene blue-marble-hybrid-1000
python3 -B mir/verification/compare_vulkan.py capture direct.json --serial "$ANDROID_SERIAL" --package "$ANDROID_PACKAGE" --scene blue-marble-hybrid-1000
python3 -B mir/verification/compare_vulkan.py compare bgfx.json direct.json
```

Use the pooled percentiles over within-swipe intervals. Individual swipe p99 values on this display usually equal the maximum. The capture excludes the gap before each first presented frame, rejects pending fences and checks that timestamps span 450–660 ms for a 540 ms swipe. This cannot measure latency to first presentation or stalls outside that span. Raw files contain the device serial and stay local.

## Direct Vulkan reference scene

The Android debug sample can run one or two SurfaceViews in a dedicated `:mir_direct` process. Its separate `libmir_direct.so` links the Android Vulkan loader and uses the same reference draw plan and texture pixels as bgfx. It owns a Vulkan 1.1 device, one graphics/present queue, a FIFO swapchain and a static pipeline. Uploads use a staging buffer and three image layers. The first implementation waits for the upload once before recording the draw commands. A single fence protects the acquire semaphore. Each swapchain image owns its own presentation semaphore and command buffer. The sample stops scheduling after 120 submissions and releases the scene when the surface is destroyed.

Create the [direct shaders](#direct-graphics-shaders) first. Use the Android NDK version from the Mir catalog. For validation only, unpack the Khronos Vulkan Validation Layers Android library into an external directory containing `arm64-v8a/libVkLayer_khronos_validation.so`. The Honor run used the upstream `android-binaries-1.4.370.0.zip` with SHA-256 `fc64f2a2276d78fbc77b9b35fe186d6ac835ff2585a89305d9b2d2c5eff63bf2`. Keep this debug dependency local. From the repository root with the target tablet selected, JDK 21 and Android SDK CMake on PATH, use the following commands.

```sh
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true -Pmir.direct=true \
  -Pmir.validationDir="$LAYER_DIR" -Pandroid.injected.build.abi=arm64-v8a :android-sample:assembleDebug
adb install -r -t mir/android-sample/build/intermediates/apk/debug/android-sample-debug.apk
adb shell am start -W -n bes.max.mir.sample/.DirectActivity --ez validation true --ez capture true
```

Check the current run in logcat for the loaded Khronos layer, `MirDirect` startup, `submitted=120` and `capture=true` before reading the private PixelCopy capture. Check the same process for `stopped frames=120` after pressing Back and for any `MirValidation` messages during the entire run. The validation option fails startup if the layer is missing. For the portrait Honor capture use the following commands.

```sh
adb exec-out run-as bes.max.mir.sample cat cache/direct.png > direct.png
ffmpeg -v error -i direct.png -pix_fmt rgb24 -f rawvideo direct.rgb
python3 -B mir/verification/check_direct_vulkan.py 1920 3000 direct.rgb
```

The check samples the grid, translucent rectangle and center disc. Preserve the logical Android viewport while rotating the mesh and swapchain extent to the reported surface transform. For raster validation add `--ez raster true` to the launch command and check the same output with `python3 -B mir/verification/check_direct_raster.py 1920 3000 direct.rgb`. Four independent atlas quadrants, a translucent rectangle and asymmetric sample points test clipping, rotation and source-over blending.

For a separate two-window run, stop the sample process and add `--ez dual true` instead. Each window owns its swapchain, commands and submission synchronization. Both share the graphics device and run serially on the main thread. The sample resizes the second window, detaches it, reattaches it and injects a device loss before submission. The coordinator retires both scenes, rejects old tokens and recreates the device once per process. Check `dual recovered` and both generation numbers in logcat. Two consecutive swapchain retries are allowed per window. A successful frame resets that window's retry count. This diagnostic does not emulate a hardware hang.

## Reference scene

One `RendererRecovery` belongs to the process graphics host. Its first successfully journaled attempt pins the implementation, backend and automatic fallback policy across surface teardown. Conflicting requests return `RestartRequired` before changing the journal. A new process may request a different implementation. Standard Mir builds ship bgfx. Android comparison builds can explicitly include Direct. Android logs the actual backend on successful startup. The iOS app uses a single Metal host.

Direct graphics hosts must explicitly advertise support. After all affected surfaces stop, `reconstruct` replaces the attempt token, invalidating queued work across those surfaces. The policy permits one device reconstruction per process, then automatic Vulkan can fall back to GLES. Forced backends and Metal stop on exhaustion. The direct driver must rebuild resources before accepting new frames. No direct driver is enabled by this policy alone.

The [native coordinator](native/include/mir/graphics/bgfx/bgfx_coordinator.h) owns one single-threaded bgfx instance per process. The clear-only probe shares the same exclusion guard. The owner submits one plan for each attached window, up to four windows. Each plan carries its own generation, camera snapshot, scene revision, tint, physical pixel clip and marker. Validation and vertex reservation precede all submissions. The renderer draws a repeating 64-unit grid, a translucent orange rectangle and an optional cyan marker in order. A successful call records submission only.

Replacing the primary window requires a restart. Resize returns a fresh generation, so plans produced before resize cannot be reused. The pinned Noop backend advertises no supported back-buffer formats. Its primary resize recreates the Noop context and secondary buffers. Mobile backends use reset for the primary and updateSwapChain for secondary targets. Noop results cannot establish mobile reset behavior.

Add `mir_bgfx_coordinator_test` and `mir_bgfx_exclusion_test` to the host build targets above. Select them with `ctest --test-dir "$out" -R 'mir_bgfx_(coordinator|exclusion)_test' --output-on-failure`.

## Android reference scene

The Android sample links Vulkan and GLES in each ABI without declaring Vulkan as a required device feature. Start a fresh sample with `adb shell am start -S -W -n bes.max.mir.sample/.MainActivity --es m23 auto`. Debug builds also accept `vulkan` and `gles`. Inspect the MirBackend log or the status line. To test bounded fallback on a Vulkan-capable device, append `--ez m23_fail_vulkan_init true` in auto mode. This deliberately rejects a submitted Vulkan scene, tears it down and attempts GLES once.

Preflight checks the actual Android surface and Vulkan capabilities. Selection requires coordinator startup and reference-frame submission. GLES also checks the current EGL surface, RGB channels and linked program. Forced Vulkan reports failure directly. Only the debug variant exposes the clear-only probe.

## Metal reference scene

Pass `m24` to the iOS sample. The Compose pane hosts a transaction-backed CAMetalLayer. Resize changes the drawable size and advances the generation. Detach and Attach restart the coordinator. The display link drives submissions while the view is active. Logs separate successful submission from drawable acquisition and positive device presentation callbacks. Simulator captures only establish visible output.

## Concurrent reference scenes

Launch Android with `--es m25 auto` or iOS with `m25`. Two independently clipped scenes share one coordinator. Drag or tap either pane and confirm that the peer stays unchanged. Touching a clipped border must leave both scenes unchanged. Exercise resize and reattachment. Android keeps both SurfaceViews in the layout, toggling visibility to destroy and recreate the native windows. The secondary detaches in place. Losing the primary restarts the coordinator on its peer. Metal uses two layers with per-layer generation and acquisition counters.

Run `sh mir/verification/mobile-graphics.sh` from the repository root with JDK 21. The runner uses the Android NDK headers, Kotlin compiler and a C++17 host compiler. Set ANDROID_NDK_HOME and KOTLIN_HOME when these are outside the default macOS Android Studio installation. It exercises backend selection, Vulkan surface requirements, coordinator adapters, dual-map controls and teardown. On macOS it also builds the single and dual Metal host tests against test doubles with assertions enabled.

## Recovery

Launch with Android extra `--es m26 safe` or iOS argument `m26-safe` to persist manual safe mode. Use `--es m26 reset` or `m26-reset` to clear the manual choice. The safe sample bypasses bgfx. Confirmed failures remain latched. One confirmed Vulkan failure selects GLES on the next automatic launch. A confirmed GLES or Metal failure selects the safe sample. Android also checks the effective safe state before launching the M19 debug probe. Resetting the manual choice cannot bypass a confirmed GLES failure.

Each attempt persists a unique token before startup. A matching native fatal marker can attribute a failure even after a confirmed presentation. Android 30+ can also match the process exit record to the attempt. An abandoned marker alone cannot establish a crash. A recoverable automatic Vulkan startup can retry once with GLES. A failed stop retains ownership and blocks replacement until teardown succeeds.

On Android the process host retains the owner and attempt if startup rollback fails. The next driver retries teardown before starting a new attempt. Contention with an existing owner leaves retries available. A terminal initialization failure clears the attempt and selects the safe sample for the rest of the process. A secondary failure after confirmed presentation also ends the attempt after teardown and disables further retries. Frame submission alone leaves presentation unconfirmed.

If an Android runtime stop fails, the process host retains the owner and attempt until the activity retries teardown on creation or restart. Surface callbacks cannot retry this stop. Successful teardown after ordinary surface loss permits another start. Limit, initialization, resource, unsupported operation and I/O failures during resize or frame submission select the safe sample after teardown, including deferred teardown. Stale generations, contention and invalid requests leave retries available.

On macOS run `sh mir/verification/android_restart/test.sh` with JAVA_HOME set to JDK 21 and `sh mir/verification/metal-restart.sh`. Both exercise host doubles. Run the common policy tests with `./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest --tests '*RendererRecoveryTest*'`.

## Motion and presentation

Use Android extras `--es m27 auto --es motion Combined` or iOS arguments `m27 Combined`. Choose Pan, Zoom, Rotation or Combined. Android debug builds accept vulkan and gles in place of auto. The letter button toggles TextureView (A) and SurfaceView (B) on Android or transaction (A) and ordinary (B) CAMetalLayer presentation on iOS. Add `alternate` to launch iOS in B. Cycle the trajectory, inset the viewport, tap to pause, exit and reopen. Check the rounded corners and both markers while moving.

Use `--es path raster` in the Android debug sample or `m27 Pan raster` in the iOS sample to draw raster tiles. The viewport accepts tap-to-pause with the Compose revision strip and marker ring hidden. From top to bottom the 14 embedded textures show a local image, a dense grid with tint at 128/255 opacity and labels, adjacent sparse level-17 tiles and a wrapped date-line pair. The probe scales translation by 0.1 and takes the square root of the zoom factor to keep the board in view. It keeps textures across swap-chain resets and reloads them after device recreation.

Both markers project the same world point. Measure the physical distance from the center of the cyan GPU disc to the center of the magenta Compose ring in a single displayed image. Use [the frozen thresholds](verification/budgets-v1.json) and retain missing markers as failures. Collect separate runs per backend and surface.

Android logs MirM27 input at callback time using System.nanoTime(). The Compose frame timestamp can be in the future. Only GLES SurfaceView with supported EGL timestamps can confirm display in this probe. Check the EGL frame ID advances once and join positive display times to input on the current surface. Vulkan and TextureView require external timing. On physical iOS the drawable callback carries its generation and revision. A replay of a paused snapshot has no new latency. Simulator acquisition, GPU submission and swap return cannot establish presentation. The samples measure synthetic callback-to-display latency and exclude hardware input delivery.

[The iOS build adaptation](deps/MetalPresentation.cmake) changes the generated Metal translation unit for the pinned bgfx version. A transaction-backed layer needs direct drawable presentation after command buffer scheduling on the submitting thread. Retain the drawables across commit and wait for scheduling once per batch. Ordinary layers retain command-buffer presentation. Keep the upstream archive and source cache unchanged. Recheck both modes on pin updates.

Run `sh mir/android-sample/src/hostTest/m27/test.sh` and `sh mir/verification/metal-motion.sh` on macOS with JDK 21. These checks cover projections, replay, ownership and simulated timing. Repeat the visible probe after renderer or platform changes.

### Frame identity and confirmation

In the M27 motion probe, scope each submission to its run, renderer owner, native surface generation and revision. Resize or replacement retires the old generation even if the native surface address or EGL ID is reused. Keep input time separate from display time.

| Path | Identity | Confirmation |
| --- | --- | --- |
| Android GLES SurfaceView | Submission revision and EGL frame ID when the counter advances exactly once | Accept one matching display timestamp with the same owner, generation, revision, EGL ID and input. Recheck the live surface before polling. |
| Android GLES TextureView or missing timestamps | Submission only | Unsupported for that submission |
| Android Vulkan via bgfx | Submission only | No displayed frame ID exposed by this path |
| Metal simulator | Submission ticket and drawable acquisition | Neither transaction mode confirms physical display |
| Physical Metal | Generation-scoped drawable callback in source | Unverified under simulator-only testing |

Android logs `generation` and the selected `backend` on submission, then `confirmedRevision` when a display timestamp arrives. Keep each launch in a separate log. The [trace join](verification/trace_motion.py) still accepts legacy records without generations for historical analysis only. Metal reports `submittedRevision` on the first frame of a generation and periodically thereafter. A submission, swap return, missing confirmation or expired poll cannot prove presentation. See [animated symbol frames](README.md#animated-symbol-frames) for the selection contract.

### Marker image clipping

Launch the Android debug motion sample with `--es m27 vulkan --es path clips --es motion Pan` or switch to `gles`. Use `m27 Pan clips` on the simulator. The top row crops a 96 × 64 image and the bottom row fits it. Each row has a square, an animated rounded rectangle and a circle. The atlas surrounds the source with magenta texels to expose filtering errors.

[MarkerClip](native/include/mir/markers/marker_clip.hpp) supplies mask dimensions, centered image placement and hit geometry. Return a clip from the symbol layer geometry resolver to retain it in the snapshot. For composite pins, return a span of `MarkerPart` values valid through sampling. Parts draw consecutively in span order under the parent ID. Give the pointer, border and photo separate local masks. Build [GPU quads](native/include/mir/graphics/bgfx/marker_quad.hpp) from that same snapshot. The shader clamps UVs to the first and last texel centers after interpolation. The submitted quad extends one physical pixel beyond the image. The shader smooths the intersection of image and mask using the original half-extents. Sampling skips scales where the float representation loses the padding or the extent and skips alpha rounded to zero in RGBA8. Hits follow the geometric silhouette and exclude fit margins. Transparent pixels inside the silhouette can still receive hits. Texture changes split ordered draws. The probe allows 4 MiB of transient marker vertices per submission.

## Graphics acceptance

The owner accepted [the M28 evidence](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/docs/5_IMPLEMENTATION_PLAN.md#mir-graphics-evidence) for entry to Stage 4 with the following exceptions. M05 limits remain unchanged. Approval to proceed does not establish hardware acceptance.

| Due | Outstanding verification |
| --- | --- |
| M40 | Use the iOS simulator for raster and motion checks per owner direction. Physical iOS hardware is unavailable. Leave device-only metrics unverified. |
| M41a.1 | Establish actual presentation identity and timing for Vulkan and Metal. Keep unsupported results explicit. |
| M41g | Verify live Compose handoff, focus and hit ownership. Keep moving markers in the GPU frame and use settled cards or a fixed panel. |
| M55–M56 | Run sustained bgfx lifecycle and crash recovery checks. Record residual limitations and direct-backend acceptance tests. |

Keep SurfaceView and transaction-backed Metal provisional. Reproduce the moving-marker failures with the [motion sample](#motion-and-presentation). Capture the cyan disc and ring during fast pans and combined motion. Visible separation breaks overlay tracking. Verify p95 at most 2 px and maximum at most 5 px on each selected physical surface. Repeat the M05 duration, cache, refresh and run matrix with actual presentation correlation and the physical M04 baseline before drawing performance conclusions.

For every backend, record frame buffering and input-to-display latency, then repeat dual-surface resize, touch, clipping, detach and reattach. Exercise reported fatal callbacks, late native crashes, deduplication, ordinary process death and safe restart independently. Confirm automatic Vulkan failure can select GLES once. A storage failure or terminal failure must leave the safe sample accessible. Keep unsupported timing, simulator results and injected markers separate from hardware acceptance.

Use `python3 -B mir/verification/collect_packaged_sizes.py "$APK" "$SIMULATOR_EXECUTABLE"` at the repository root. Supply the actual simulator executable. The collector reports archive payloads and file lengths. These do not estimate installed size, release size or memory consumption.

## Motion revision probes

In the M27 sample the upper strip records the camera revision used for the GPU scene. The lower strip is drawn by the Compose canvas from the same immutable value as its ring. Each row starts with red and green (reversed for Compose), then 24 low revision bits and their bytewise XOR in most significant bit order, then white and black. Each cell covers 6 × 12 physical pixels. Viewports smaller than 240 × 100 omit both strips. Compare within a single run and surface lifetime. Revisions identify submissions, not elapsed display intervals.

From the repository root run `python3 -B mir/verification/measure_motion.py frame-1.png frame-2.png` with FFmpeg on PATH. Supply lossless, unscaled motion captures in order. The JSON reports Compose minus GPU in revisions and pixels. A negative revision difference means Compose shows an older snapshot. Gaps between screenshots count unseen revisions, which can include normally displayed frames. Missing, ambiguous or corrupt strips cannot establish agreement. The decoder recognizes sRGB and the measured Honor primaries. Check the palette before interpreting missing strips on another display.

Save one JSON report per launch as `sample-backend-motion.json` and the matching Mir log as its sibling `.log`. Run `python3 -B mir/verification/trace_motion.py *.json` in the repository root with the report paths. The trace joins the GPU revision to a unique submission, then owner, input and EGL ID to a unique display record. A physical Metal presentation can provide input and display times directly. Ambiguous or unavailable clocks remain empty. For the [S3 replay](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/benchmarks/mir/graphics/live-revisions.csv), A denotes the iOS simulator in transaction mode. Compose lagged Mir in 37 of 48 captures and matched in 11. Only the 16 GLES captures had correlated display times. The strips measure relative revision order. They cannot identify the scheduler responsible for the delay.

For the S4 controls launch the Android debug sample with `--es m27 gles --es motion Combined --es path gpu` (or `vulkan`). On the iOS simulator pass `m27 Combined gpu`. Repeat with Pan, Zoom and Rotation and substitute `live` or `late` for the path. Live draws the ring in Compose. Late holds one GPU sample during continuous motion. This increases the age of the map input and assumes a scheduler offset that may change. The Android controls retain the API 29 SurfaceView path.

GPU mode draws a reusable marker texture in the same submission as the cyan reference, with the ring centered on the projection and a white glyph ending about 20 px above it. The lower strip still tracks Compose. In this control `distance_px` measures GPU ring to reference alignment, while `delta` measures Compose revision minus GPU revision. Small distances here say nothing about live UI synchronization. Compare the [GPU control](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/benchmarks/mir/graphics/gpu-revisions.csv) and [delayed submission](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/benchmarks/mir/graphics/late-revisions.csv) with the live replay above. In all three datasets, coordinates identify ring alignment only. Every ios,A row denotes simulator Metal in transaction mode. Physical Metal timing remains unavailable.

Use path `base` to test the bottom anchor independently. The renderer crops the white pin from the same texture through its last opaque row and places the bottom midpoint on the projected coordinate. The cyan disc remains visible around it. The magenta calibration ring is absent, so the two-marker decoder should report an incomplete pair in this mode.

For this control only, run `python3 -B mir/verification/measure_base_motion.py captures/*.png` on unscaled, single-pin M27 screenshots. It reports the bottom midpoint of the white pin minus the cyan bounding box center, with positive y down. Inspect the capture if the pin is clipped or another white shape overlaps the search window. This detector tests small local displacement only. Missing geometry or GPU revisions fail the command. The sample plan struct is internal to the experiment. Rebuild all native consumers together when its fields change.

## Marker Lab

Launch the standalone Android debug sample with `adb shell am start -S -n bes.max.mir.sample/.MainActivity --es path lab` or the iOS probe with arguments `m27 Pan lab`. The schematic map and three generated landscape thumbnails are local Compose fixtures. This isolates gesture handling and drawing from the M27 scheduler tests.

Tap the background to retarget the pin. Tap the pin repeatedly to open details, open the live card and return to the symbol. Save changes local state only. Use Tab and Enter to check keyboard focus. Tap the stack to select the top visible photo and reverse the fan, or use Next photo. Switch between square, circle and rounded clips. Repaint changes one image revision. Live requests a new revision every 500 ms. Scroll the control rows horizontally on narrow screens.

Select the motion driver and repeat Hide and Show. Screen and Pin count completed compositions after the first in their respective scopes. Updates count individual scale and alpha changes between pin commits. Fills count cached ImageBitmap creations. Raster times the latest creation. Request to draw ends when Compose records the matching image draw, before presentation. Skipped counts requests superseded before drawing. The CPU cache holds no bgfx handles and these counters cannot measure driver uploads.

With JDK 21, Kotlin and a C++17 compiler available, run the focused checks from the repository root.

```sh
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest --tests '*Marker*' --offline --console=plain --no-configuration-cache --max-workers=3
sh mir/verification/photo_stack/test.sh
sh mir/verification/properties/test.sh
python3 -B mir/verification/dense/test_dense.py
python3 -B -m unittest discover -s mir/verification -p 'test_*motion.py'
```

Run `sh mir/verification/dense/run.sh` to print a fresh CPU replay. Alternate this with `sh mir/verification/dense/run.sh reverse` for three pairs of independent processes. Group each run by object count and image mode and take the median of frame_ns divided by one million. Compare counters with the [recorded run](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/docs/5_IMPLEMENTATION_PLAN.md#mir-graphics-evidence). Timings vary with JVM warm-up, collection and host load.

### Raster transition comparison

For 2×2 texture pages, `mir_bgfx_raster_atlas_frame` accepts a 64-bit slot mask. Mark only even-sized page textures in the current submission. Each quadrant has its own texel-center bounds. The ordinary raster path and marker clipping retain their existing sampling behavior. Page uploads share the 8 MiB submission limit. Host coverage includes the highest slot, odd-size rejection and the half-texel offsets of a non-square page.

After building the simulator framework, run `sh mir/iosApp/link.sh iphonesimulator transitions`. Install `mir/build/iosSimulatorArm64/TransitionBoard.app` on the simulator and launch with `m27 Pan raster`. The comparison build uses the same sample bundle ID. Reinstall MirProbe.app for normal motion runs.

The [Metal comparison](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/benchmarks/mir/graphics/raster-transitions.png) shows instant replacement on the left and adaptive replacement on the right. From top to bottom the samples use 0, 24, 60 and 120 ms after arrival. A block-sampled local image gains detail while the label moves four texels. Both columns use the same source PNGs. The board displays fixed time samples and cannot measure animation cadence.

## Native dense replay

Use the [clip probe](#marker-image-clipping) launch commands with `shared` or `unique` instead of `clips`. The native replay animates a 100 × 100 grid, with its first circle offset for centroid measurement. The images use generated 8 × 8 pixels. The unique path admits two atlas pages per frame. Slots stay assigned until teardown, so this workload does not test GPU fence reuse. Capture `M41h` from MirM27 on Android or simulator console output. Filter to zero missing and zero uploads for warm frame statistics. Measure paused alignment in surface pixels after subtracting the surface origin.

## Isolated overlays

The primary bgfx coordinator accepts up to eight intervals in preorder. Paired panes use separate targets. Children render before their parent in sequential views after the reserved window IDs. One frame advance follows the final pane. Ordinary frames bypass this path.

Targets use premultiplied RGBA8 and integer bounds rounded outwards in pane pixels. The device pool rounds capacity up in 64-pixel blocks and binds a fresh view for each use. The intermediate budget is four rounded surface areas including blur margins, clamped to 8–64 MiB. The 128 MiB raster partition and the 8 MiB upload allowance remain independent. Command order permits reuse of a fitting target. Each successful submission retires unused entries, including all intermediates on return to ordinary drawing. The owner releases their logical charge after single-threaded bgfx processes the queued destroy commands. Driver allocations can outlive that point. A rejected resize can require one plain submission before retrying with larger targets. A rejected frame must retain the previous interaction snapshot and retry from original draws. Resize on Noop recreates the device and requires texture reload.

Call `frame.composeOverlays(groups)` after vector insertion. Stage the resulting object with the shared slot cache and submit its frame and packed groups together. Use Android `composedFrame` or iOS `submitComposed`. Indexed placement stays on the base map. Alpha coverage uses an integer-aligned texture and destination-in. Screen uses one fixed-function draw. Multiply preserves destination alpha during the first RGB pass, then adds the source contribution outside destination coverage and updates alpha. Allow one extra byte of rounding error for the intermediate RGB result. No active attachment is sampled.

Use `frame.decorateOverlay(group, LayerDecoration(12, 0x80000000.toInt(), 3, 5))` for one dynamic shadow. A zero offset gives a glow. The source includes offscreen casters. After masking, two GPU passes average alpha horizontally and vertically with transparent exterior samples. The original content is then composited over the tint and group opacity applied once. Selection follows the original masked content. If allocation fails, re-stage `source.withoutDecoration()` to preserve the mask. Scene Canvas callers can decorate flattened artwork on the CPU.

The effect program shares the fixture vertex shader. To refresh its pinned fragments after a source edit, use the verified shaderc from the repository root.

```sh
s=mir/native/shaders
for spec in 'vulkan android spirv10-10' 'gles android 300_es' 'metal ios metal20-11'; do
    set -- $spec
    mir/build/deps/host/shaderc -f "$s/effect.fs.sc" -o "$s/prebuilt/effect.$1.fs.bin" \
        --type fragment --platform "$2" --profile "$3" --varyingdef "$s/fixture.varying.def.sc" \
        -i mir/build/deps/bgfx-src/bgfx/src --Werror
done
(cd "$s" && shasum -a 256 effect.fs.sc prebuilt/effect.*.fs.bin > effect.sha256)
```
