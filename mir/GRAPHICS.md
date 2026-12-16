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
