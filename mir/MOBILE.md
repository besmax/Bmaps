# Mir mobile build

Enable mobile targets with `-Pmir.mobile=true`. The default standalone or composite build only configures JVM targets and requires no mobile SDK.

| Target | Library and sample floor | Build inputs |
| --- | --- | --- |
| Android | API 29 | AGP 9.1, compile SDK 37.0, NDK r28.2.13676358 and SDK CMake 3.22.1 |
| iOS device and simulator | iOS 16.0 | Xcode iPhoneOS and iPhoneSimulator SDKs, CMake 3.22 or later, and Ninja |

The Android `:mir-core` Android runtime variant depends on the `:mir-android-native` AAR. CMake builds `libmir.so` for `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. It links the C++ runtime statically and sets 16 KB ELF load-segment alignment for each ABI. AGP keeps its CMake staging directory under the native module. On Android, createMirSession() loads libmir.so through JNI. The native driver retains a global reference to the surface token until detach or close. Any future page-size-dependent native code must query the operating system for the runtime page size.

On iOS, Mir builds separate arm64 archives for devices and simulators. Each target's cinterop klib embeds its archive, exposes `mir/mir.h` as `bes.max.mir.cinterop` and carries the `-lc++` linker option.

For a future Bmaps integration, the existing composite substitutes `bes.max.mir:mir-core:0.1.0-SNAPSHOT`. With mobile targets enabled, Bmaps `:shared` can link the iOS variant through its dependency graph. Its Kotlin/Native link consumes the embedded archive and C++ runtime option when it produces the application framework. The consuming Kotlin/Native link and Xcode host must target iOS 16.0 or later. Framework generation stays in `:shared`. Android packages the native AAR through the `:mir-core` runtime dependency.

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
