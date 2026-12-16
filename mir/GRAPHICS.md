# Mir graphics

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
