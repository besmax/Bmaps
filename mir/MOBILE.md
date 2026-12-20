# Mir mobile build

Mobile targets and graphics are enabled by default in standalone and composite builds. See [source profiles](README.md#connecting-mir). Prepare the [locked sources](GRAPHICS.md#pinned-inputs) before native compilation.

| Target | Library and sample floor | Build inputs |
| --- | --- | --- |
| Android | API 29 | AGP 9.1, compile SDK 37.0, NDK r28.2.13676358 and SDK CMake 3.22.1 |
| iOS device and simulator | iOS 16.0 | Xcode iPhoneOS and iPhoneSimulator SDKs, CMake 3.22 or later, and Ninja |

The Android `:mir-core` Android runtime variant depends on the `:mir-android-native` AAR. CMake builds `libmir.so` for `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. It links the C++ runtime statically and sets 16 KB ELF load-segment alignment for each ABI. AGP keeps its CMake staging directory under the native module. On Android, createMirSession() loads libmir.so through JNI. The native driver retains a global reference to the surface token until detach or close. Any future page-size-dependent native code must query the operating system for the runtime page size.

The Android Direct binding lives in `src/mirDirectAndroid/kotlin` and joins the renderer only with `-Pmir.direct=true`. The standard Android archive must contain the bgfx binding and exclude the Direct and sample classes. The mobile [consumer check](README.md#local-publication) inspects the actual archive.

On iOS, Mir builds separate arm64 archives for devices and simulators. Each target's cinterop klib embeds its archive, exposes `mir/mir.h` as `bes.max.mir.cinterop` and carries the `-lc++` linker option.

The graphics variant embeds the renderer archives and carries the Apple framework flags through [its cinterop definition](mir-core/src/nativeInterop/cinterop/mir-renderer.def). The consuming application owns its umbrella framework.

## Android Studio sync

The mobile Gradle build can run the iOS archive tasks during IDE sync to prepare Kotlin/Native interop. Each task looks for CMake and Ninja on the Gradle process PATH, then resolves missing tools from the Android SDK CMake package pinned in `gradle/libs.versions.toml`. Install that version through SDK Manager. No shell PATH change is needed for these tasks.

Mir is an independent Gradle build. When the IDE does not supply `ANDROID_HOME`, set `sdk.dir` in the ignored `local.properties` at the Mir root as well as in the consuming build. Copy only the SDK location. Direct shell commands that invoke CMake still need the tools on PATH.

## Host verification

From the repository root, set `MIR_DIR` to the Mir build directory and run the focused linkage checks with JDK 21. Substitute the SDK location in `ANDROID_HOME` if needed.

```sh
export PATH="$HOME/Library/Android/sdk/cmake/3.22.1/bin:$PATH"
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
./gradlew -p "$MIR_DIR" -Pmir.mobile=true \
  :mir-android-native:bundleReleaseAar \
  :mir-core:linkDebugTestIosArm64 :mir-core:linkDebugTestIosSimulatorArm64
python3 "$MIR_DIR/verification/check_mobile_linkage.py" android \
  "$ANDROID_HOME/ndk/28.2.13676358" \
  "$MIR_DIR/mir-android-native/build/outputs/aar/mir-android-native-release.aar"
python3 "$MIR_DIR/verification/check_mobile_linkage.py" ios \
  "$MIR_DIR/mir-core/build/bin/iosArm64/debugTest/test.kexe" \
  "$MIR_DIR/mir-core/build/bin/iosSimulatorArm64/debugTest/test.kexe"
```

These checks inspect Android ELF segments and link a C consumer for each ABI. The iOS checks link test executables and inspect their Mach-O platform, deployment floor and C ABI symbols. Both checks run on the host without executing the target binaries.

For the JNI ownership tests on a host with JDK 21, set JAVA_HOME and run these commands from the repository root.

```sh
cmake -S mir -B mir/build/jni -G Ninja -DMIR_HOST_JNI=ON -DBUILD_TESTING=OFF
cmake --build mir/build/jni --target mir_core
./gradlew -p mir -Pmir.jniHostDir="$PWD/mir/build/jni" :mir-core:jvmTest --tests '*AndroidMirDriverTest'
```

On arm64 iOS, createMirSession() calls the embedded archive through cinterop. A StableRef owns the surface token for each successful attachment. Detach or close releases it on the creating thread. Both mobile drivers transfer copied byte buffers independently of session ownership.

## Surface probes

Prepare the [pinned graphics inputs](GRAPHICS.md#pinned-inputs) and [host shader compiler](GRAPHICS.md#offline-shaders) for sample builds. Set both `-Pmir.mobile=true -Pmir.samples=true` to include the sample modules. Run the following from the repository root with the tool paths above.

```sh
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:jvmTest :android-sample:assembleDebug
./gradlew -p mir -Pmir.mobile=true -Pmir.samples=true :mir-sample:linkDebugFrameworkIosSimulatorArm64
sh mir/iosApp/link.sh
```

The simulator bundle is at `mir/build/iosSimulatorArm64/MirProbe.app`. For a device, substitute `linkDebugFrameworkIosArm64` and run `sh mir/iosApp/link.sh iphoneos`. The resulting device bundle requires provisioning and signing. The static MirProbe framework belongs only to the sample composition root.

A and B select TextureView and SurfaceView on Android. On iOS they select CAMetalLayer with and without transaction presentation. Cycle the motion control through pan, zoom, rotation and combined motion. The resize control changes the inset. Tap the overlay or the pause control to freeze the marker. Check clipping at the rounded corners, return from the background and switch candidates repeatedly. The cyan disk comes from the platform producer. Compose draws the magenta ring. Both use the same physical pixel coordinates and frame time. The trajectory reverses at the viewport margin and at zoom limits of ±1 level.

For Android 10, capture uncompressed frames with `adb exec-out screencap`. Skip the 16-byte header for this API 29 RGBA8888 capture and measure the distance between mean pixel coordinates of exact cyan and magenta. Use `adb shell dumpsys SurfaceFlinger --list` to find the activity and SurfaceView layers, then `adb shell dumpsys SurfaceFlinger --latency LAYER`. Quote the layer name in the device shell. Use column two of complete rows, discarding zero and pending timestamps. The ring buffer covers only recent presentations. TextureView shares the window trace. Keep screenshots separate from timing samples.

On iOS, pass the launch argument `probe` to enter diagnostics. Additional arguments `alternate` and one of `Pan`, `Zoom`, `Rotation`, `Combined` select the initial state. Device logs pair marker coordinates and input stamps with positive Metal drawable presentation times. The simulator SDK lacks the presented handler. Its screenshots only check visual behavior.

### Provisional observations

On the API 29 arm64 emulator (720 × 1280, SwiftShader, 60 Hz, 4096-byte pages), six captures per motion gave these distances in physical pixels. The two 24-frame samples are diagnostics. They cannot establish physical acceptance.

| Android candidate | Pan max | Zoom max | Rotation max | Combined max | Overall nearest-rank p95 |
| --- | ---: | ---: | ---: | ---: | ---: |
| TextureView | 17.44 | 2.31 | 1.14 | 17.50 | 17.44 |
| SurfaceView | 0.14 | 0.25 | 0.19 | 0.22 | 0.22 |

SurfaceView is the provisional Android choice. Its separate SurfaceFlinger layer and window each returned 127 presentation times with 17.60 ms p95 interval. The window-only capture returned 23.23 ms p95 and included the switch between candidates. These short captures cannot establish pacing. Both variants displayed the overlay after resize. SurfaceView also retained the paused overlay after background and resume. Repeat with physical devices and the M27 bgfx producer before approving synchronization.

The iPhone 17 Pro simulator on iOS 26 produced three 1206 × 2622 screenshots per motion and mode. The table shows the largest center distance per motion. PNG colors were classified by dominant cyan and magenta channels. The drawable presentation API is unavailable on this simulator.

| iOS candidate | Pan | Zoom | Rotation | Combined |
| --- | ---: | ---: | ---: | ---: |
| Transaction | 17.43 | 2.20 | 1.59 | 18.02 |
| Independent | 33.31 | 2.06 | 2.50 | 32.03 |

Both exceeded the 5 px maximum. Use transaction presentation provisionally for the sample. Synchronization remains open. Avoid fixed frame offsets inferred from simulator timing. The simulator linker warned that the Skiko ICU data object targets 18.5. The iOS 16 deployment setting alone does not establish launch compatibility there.

On a physical Honor ROD2-W09 (Android 16, arm64, 1920 × 3000, 4 KB pages), the M15 probe produced three screenshots per motion per candidate. Exact sRGB marker matching found no pairs. Repeating the capture with the measured interior RGB colors (117, 251, 253) and (234, 51, 247) gave the following center distances. The window trace reported 126 presentation times per candidate with a median interval of 16.63 ms. No separate physical SurfaceView trace was verified.

| Honor candidate | Pan max | Zoom max | Rotation max | Combined max |
| --- | ---: | ---: | ---: | ---: |
| TextureView | 17.47 | 1.53 | 0.22 | 13.73 |
| SurfaceView | 0.12 | 0.10 | 1.32 | 0.08 |

These are short diagnostic runs on one device. The owner still needs comparable longer traces for acceptance.

## Interactive Android sample

Install `mir/android-sample/build/outputs/apk/debug/android-sample-debug.apk` on API 29 or later. Launch `bes.max.mir.sample/.MainActivity`. The default SurfaceView stays behind Compose inside a rectangular viewport. Compose handles pan, pinch and rotation. Each gesture batch updates the camera through the public session API. The disk and ring use one projected snapshot. The sample attaches a surface only at a positive physical size, detaches on loss or resize and closes the session on exit. Reopen creates a fresh session. Use **Compare surfaces** or launch with `--ez probe true` for the diagnostic.

On Honor ROD2-W09, the interactive sample launched, moved the marker by approximately 279 px horizontally on a swipe, and returned to the starting position after exit and reopen. Both markers were within 0.1 px at all three settled checks.

## Interactive iOS sample

The default entry point opens a transaction-backed Metal layer under the Compose overlay. UIKit clips it to the viewport. The view converts bounds to physical pixels using the current window screen scale before reporting a usable surface. Inactivity, loss of a window, disposal or a zero size withdraws the attachment. The producer obtains and submits each drawable locally. The session only keeps a surface token. The exit and reopen controls destroy and recreate the session and native view. The gesture handler submits a single camera batch per transform.

On the iOS 26 simulator the first static frame initially lacked the Metal disk. Skipping placeholder submissions until attachment fixed this. Three subsequent independent launches showed coincident disk and ring centers in the captured static frame. Motion acceptance and a launch on iOS 16 remain pending.

Interactive producers query the current attachment before drawing after resize or reattachment. Gesture stamps are elapsed nanoseconds since viewport creation. No correlation to compositor clocks is recorded, so these captures cannot establish input latency. The JNI host tests check camera anchor math independently of the overlay alignment samples.

The final gesture filter preserves valid parts of a mixed input. A zero or nonfinite zoom no longer discards a valid pan or rotation. The core still validates submitted batches atomically. Two simulator launches after the final review produced zero center distance in the static marker check.
