# Mir

Mir is an independent Gradle build. Its JVM test support module uses the Maven coordinates `bes.max.mir:mir-test-support:0.1.0-SNAPSHOT`. Mir owns its settings, convention build and version catalog.

See the [distribution boundary and coordinates](DISTRIBUTION.md).

## Connecting Mir

Mir is available from [Maven Central](https://repo.maven.apache.org/maven2/io/github/besmax/mir/). In an existing Compose Multiplatform project, include `mavenCentral()` and `google()` in the dependency repositories and add one dependency to `commonMain.dependencies`.

```kotlin
implementation("io.github.besmax.mir:mir-compose:0.1.0-alpha01")
```

Choose `mir-core` instead for a Kotlin plane without Compose. The Compose dependency brings core and the Android runtime pulls in its native AAR. Use Gradle Module Metadata. Keep one version across all targets. Review [permissions and notices](DISTRIBUTION.md#redistributing-binaries) before integrating. The [standalone example](GUIDE.md#run-the-maven-preview) uses an isolated local repository for release rehearsals.

The [engineering snapshot](#local-publication) and composite use `bes.max.mir:mir-compose:0.1.0-SNAPSHOT`. To switch to the preview, remove source substitution and the snapshot dependency, enable Maven Central and update the coordinate. Kotlin imports remain unchanged. Check transitive dependencies too. For a JVM application run `gradle dependencyInsight --configuration runtimeClasspath --dependency mir-core`. Gradle can resolve both groups together even though they contain duplicate classes. Inspect the full dependency report for both `bes.max.mir:` and `io.github.besmax.mir:` across modules. Check `debugRuntimeClasspath` and `releaseRuntimeClasspath` on Android and each target’s compile configuration in KMP. Remove the old dependency at its source.

For source development, add `includeBuild("../mir")` to the consumer settings. The checkout directory and the included build name are arbitrary. Prepare the [pinned graphics inputs](GRAPHICS.md#pinned-inputs) before compiling mobile graphics from source.

| Source configuration | Result |
| --- | --- |
| No properties | JVM, Android and iOS, Compose, mobile bgfx bindings |
| `-Pmir.mobile=false` | Portable JVM and Compose tests without mobile SDKs |
| `-Pmir.renderer=false` | Mobile core without graphics bindings |
| `-Pmir.compose=false` | Core development without Compose |
| `-Pmir.samples=true` | Opt into samples on mobile with Compose. |
| `-Pmir.direct=true -Pmir.driver=direct` | Experimental Android Direct driver with mobile rendering. Generate the [Direct shaders](GRAPHICS.md#direct-graphics-shaders) first. |

Flags take lowercase `true` or `false`. A renderer requires mobile targets. The [build profile tests](verification/test_build_profiles.py) check a standalone checkout and a consumer that names the included build `atlas`. See [mobile requirements](MOBILE.md) and [the Compose guide](GUIDE.md#compose).

## Developer guide

Start with a [pickable pin](GUIDE.md#quick-start) or open the [executable cookbook](COOKBOOK.md). The recipes cover an [offline map](COOKBOOK.md#offline-map), a [live navigator](COOKBOOK.md#live-navigation) and an [image inspector](COOKBOOK.md#image-inspection).

| Task | Guide |
| --- | --- |
| Choose an owner and place objects | [Architecture](GUIDE.md#architecture), [coordinates](GUIDE.md#coordinates), [camera](GUIDE.md#camera) |
| Compose the scene | [Raster](GUIDE.md#raster), [layers](GUIDE.md#layers), [markers](GUIDE.md#markers), [clustering](GUIDE.md#clustering) |
| Handle input and presentation | [Gestures](GUIDE.md#gestures), [animation](GUIDE.md#animation), [Compose](GUIDE.md#compose) |
| Diagnose issues | [Performance](GUIDE.md#performance), [troubleshooting](GUIDE.md#troubleshooting) |
| Integrate and upgrade | [Standalone samples](GUIDE.md#standalone-samples), [API stability](GUIDE.md#api-stability), [local publication](#local-publication) |

### API reference

From the repository root, run `./gradlew -p mir -Pmir.dokka=true -I "$PWD/scripts/check_mir_dokka.gradle" :verifyMirDokka` with JDK 21, CMake and Ninja on the PATH on macOS. Open `mir/build/dokka/html/index.html`. Set `-Pmir.mobile=false` for the portable reference. Ordinary builds do not load Dokka.

Run `python3 -B scripts/check_mir_kdoc.py` with the matching Kotlin/Native distribution to check production API coverage. Native contracts live in [the public headers](native/include/mir). Domain folders hold canonical headers and forwarding headers preserve earlier include paths.

## Standalone host check

Use Gradle 9.3.1 on `PATH` and set `JAVA_HOME` to a JDK 21 installation. Run the standalone smoke check from the Mir directory.

```sh
gradle -Pmir.mobile=false -I verification/bootstrap.init.gradle.kts :mirStandaloneSmoke --no-configuration-cache
```

The check verifies the module's coordinates, its JVM convention and its test dependency graph. To verify isolation, copy the Mir directory outside Bmaps, excluding Gradle caches and build outputs, and run the same command from that copy. The build requires only Gradle and the JDK.

## Local publication

From the repository root with Gradle 9.3.1, JDK 21 and cached dependencies, run the following offline checks. The mobile pass also requires the [mobile toolchains](MOBILE.md), Android NDK 28.2.13676358, CMake 3.22.1 and Xcode with the arm64 simulator SDK.

```sh
sh mir/verification/publication-smoke.sh portable
sh mir/verification/publication-smoke.sh mobile
```

The default smoke scope is mobile. Set `GRADLE` to the executable if needed. Each run publishes into a temporary directory, checks artifact contents, copies the [consumer](verification/publication-consumer) into a clean build without included builds and resolves the Mir group exclusively from that repository. Both runs execute JVM camera and fixture code plus a [floor plan](verification/publication-consumer/src/commonMain/kotlin/smoke/FloorPlan.kt) with local coordinates, room extrusion, tilted projection and label history. Mobile also assembles an Android consumer, checks the transitive native library in all four ABIs and links arm64 iOS executables for the device and simulator.

The mobile profile uses the catalog version for `mir-compose`, `mir-core`, `mir-android-native` and `mir-test-support`. The portable profile inserts `-portable` before the snapshot suffix, currently `0.1.0-portable-SNAPSHOT`. Use matching versions for every dependency. The [independent consumer](verification/publication-consumer) exercises the transitive API without composite substitution.

To create a local graphics repository, prepare the [graphics inputs](GRAPHICS.md#pinned-inputs) and use `gradle -p mir -Pmir.publicationRepository=/absolute/path publishAllPublicationsToMirLocalRepository` from the checkout parent. Choose a fresh directory. Only the standalone mobile graphics and portable profiles with Compose are eligible. Mobile publication requires macOS and Xcode to produce both Apple variants. Samples, Direct, Maven Local and remote repositories are excluded. Verify the [packaged artifacts](verification/publication_check.py) and preserve the licensing information before redistribution.

## Bmaps composite check

Run the composite smoke check from the Bmaps root.

```sh
./gradlew -I mir/verification/bootstrap.init.gradle.kts :mirCompositeSmoke --configure-on-demand --no-configuration-cache
```

The check requests the Maven coordinates in an isolated configuration and verifies that Gradle selected `:mir-test-support` from the `:mir` included build. Bmaps consumes Mir through its map engine adapter. The check resolves the JVM dependency graph without assembling the application.

## Raster comparison fixtures

From the Bmaps root, run the focused JVM tests and export the assets to a new or empty directory. The tests compile the exporter.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -p mir :mir-test-support:test --tests '*RasterFixture*' --offline --console=plain
/opt/homebrew/opt/openjdk@21/bin/java -cp mir/mir-test-support/build/classes/java/main \
  bes.max.mir.fixtures.RasterFixtureExporter /tmp/mir-raster-fixtures
```

Copy the exported directory into an Android or iOS comparison host as test assets, preserving relative paths. The bundle contains standard PNGs and a UTF-8 `coverage.json` manifest. The Java exporter also exposes `RasterFixtureExporter.export(Path)` to JVM callers.

Manifest version 1 describes the 96 × 64 `local.png` in top-left-origin image pixels. Each tile set uses Web Mercator XYZ with a top-left origin and a 2^z × 2^z matrix. One 64 × 64 PNG spans each covered tile. Each layer lists its available `[z,x,y]` coordinates, with PNG paths of the form `<tile-set>/<layer>/<z>/<x>/<y>.png`. Draw layers in manifest order from bottom to top using source-over alpha. Unlisted coordinates have no source tile. A listed, fully transparent tile still has coverage. When `wrapX` is true, normalize x modulo 2^z before checking coverage.

| Asset | Coverage and pixel features |
| --- | --- |
| `local.png` | Opaque synthetic landscape with a sky, sun, hill and road. |
| `dense/grid` | Complete levels 0–2 with one-pixel lines every 20 source pixels, measured from the level origin across tile edges. |
| `dense/tint` and `dense/labels` | Level 1 overlays with a rectangle at alpha 128 and a sharp, two-pixel-scale `MIR` bitmap. Both cross the boundary between the two northern tiles. The southwest tint tile is fully transparent. |
| `sparse/base` | Two horizontally adjacent tiles starting at the matrix center at levels 8, 11, 14 and 17. Each tile has a white diagonal cross over a level- and column-dependent opaque color. |
| `date-line/base` | Level 2 row 1 in columns 3 and 0, with a red stripe spanning the antimeridian and horizontal color bands that meet across the seam. |

The host tests freeze SHA-256 checksums of decoded, row-major ARGB bytes. This keeps pixel verification independent of the PNG encoder's compression choices.

The native `mir_tile_decode_test` includes the exporter's `dense/grid/1/0/0.png` and `dense/tint/1/0/0.png` as frozen inputs. The other PNGs in `native/tests/raster/png` exercise RGB row filters, unsupported grayscale and malformed zlib streams.

Use `mir::TileDecodeQueue` from `mir/tile_decode.hpp` on a single owning thread. Reserve an IO slot before starting a read, cap the reader at `maxEncodedBytes`, and call `cancelRead` if the read fails. Keep request IDs unique until all callbacks for the request have returned. If `completeRead` reports `busy`, retain the bytes and retry after a decode slot opens. Each `decodeOne` call processes at most one tile synchronously and needs a free staging slot. The decoder accepts non-interlaced 8-bit RGB and RGBA PNGs and produces top-down, straight-alpha RGBA8 pixels. The caller checks source revisions before submitting pixels to the renderer. Call `discard(id)` to release a stale IO reservation, queued encoded tile or staged image. It returns true when it removes the request. After `takeUpload`, the ID and upload slot stay reserved until the owner calls `finishUpload` when the consumer has finished with the pixels.

`maxDecodePeakBytes` defaults to 16 MiB and bounds the data buffers for one synchronous decode. Before reserving IDAT storage, the decoder charges twice the encoded PNG size (queued input plus capacity for concatenated IDAT), the filtered rows (`height * (1 + width * channels)`), the output (`4 * width * height`) and 64 KiB for zlib. A capped allocator enforces the zlib allowance. A tile that exceeds the budget returns `tooLarge` and releases its decode slot. Other queued tiles, caller-owned buffers, stack space and allocator overhead are outside this per-tile budget.

## Renderer replay and frame capture

The JVM module owns both wire formats in `bes.max.mir.replay`. `RendererReplay` and `FrameCapture` each provide `parse(String)` and `encode()`. Files are UTF-8 TSV with one record per line, literal tabs between columns, and LF output. There is no escaping or quoting. Identifiers start with an ASCII letter, digit or underscore and may also contain dots and hyphens after the first character. Reasons and checkpoint values are nonblank text without control characters. Unknown versions, unknown tags and invalid rows are rejected.

### Replay version 1

| Row | Columns after the tag |
| --- | --- |
| `MIR-REPLAY` | `1` |
| `scenario` | Scenario ID, `cold` or `warm` |
| `unsupported` | Scenario ID, reason |
| `seed` | Relative fixture asset path |
| `at` | Elapsed nanoseconds, order, event, event arguments |

The header is followed by one `scenario` or `unsupported` row. An unsupported replay ends there. A cold replay starts with an empty tile cache. A warm replay clears the cache and primes it with the listed assets in seed order before dispatch. Warm replays require at least one seed. Seeds are unique and precede the timed rows. Asset paths use slash-separated identifiers relative to the fixture root.

Replay sorts timed rows by elapsed nanoseconds and then by explicit order, both nonnegative 64-bit integers. Each pair is unique. The target receives a virtual clock at zero in `start` and reads the current event time during each synchronous callback. The clock advances without sleeping. `play` returns false for an unsupported scenario and skips callbacks.

| Event | Arguments and units |
| --- | --- |
| `set` | Center X and Y in fixture coordinates, positive screen pixels per fixture unit, absolute clockwise rotation in degrees |
| `pan` | Content displacement X and Y in screen pixels |
| `pinch` | Anchor X and Y in screen pixels, positive scale multiplier |
| `rotate` | Anchor X and Y in screen pixels, clockwise rotation delta in degrees |
| `request` | Unique request ID, relative asset path |
| `complete` | Request ID, `ready`, `missing` or `corrupt` |
| `checkpoint` | Unique checkpoint ID, expected state text |

Camera values are finite decimal numbers. Screen axes point right and down, and anchors are offsets from the viewport center. The target applies the camera inputs and supplies the state text for each checkpoint. Replay stops at the first mismatch. Every tile request has exactly one later completion in replay order. The target delivers the scripted outcome at that point and reads the fixture bytes for successful results. The difference between request and completion times models read delay.

The packaged [M02 sample](mir-test-support/src/main/resources/bes/max/mir/replay/m02-dense.tsv) uses normalized Web Mercator coordinates and paths from the exported dense pyramid. It checks state before a delayed grid tile arrives and after a missing tint tile and an injected corrupt label tile complete. The checkpoint values record the host test adapter's pixel offsets, scale, rotation, and counts of ready, missing, corrupt and pending tiles.

### Frame capture version 1

| Row | Columns after the tag |
| --- | --- |
| `MIR-CAPTURE` | `1` |
| `scenario` | Scenario ID |
| `unsupported` | Scenario ID, reason |
| `frame` | Unique frame ID, input stamp, submission stamp, actual presentation stamp |

The header is followed by one `scenario` or `unsupported` row. A supported capture may contain zero or more frame rows. An unsupported capture ends after its reason. Each stamp has three columns for a signed 64-bit nanosecond timestamp, measurement source ID and clock domain ID. Use `-` in all three columns when a stage is unavailable. Frame rows retain capture order.

Identify the producer of each timestamp, for example `motion-event`, `renderer-submit` or `compositor-present`. Use a shared clock domain ID only when stamps have the same time base and origin. Timestamps within a frame must advance or stay equal across stages that share a domain. A presentation stamp requires a measurement of actual display presentation from the platform. Keep it unavailable when the platform only reports submission or an estimate.

From the Bmaps root, run the focused replay and capture tests.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -p mir :mir-test-support:test --tests '*Replay*' --offline --console=plain
```

## M05 frozen budgets

The owner approved the [v1 thresholds](verification/budgets-v1.json) on 2026-12-16. Approval covers thresholds only. Physical M04 evidence is pending and measured renderer comparisons remain blocked. Emulator results are diagnostic only.

From the Bmaps root, verify the complete selection and run its independent contract tests.

```sh
python3 -B mir/verification/check_budgets.py
python3 -B -m unittest discover -s scripts -p 'test_mir_budgets.py'
```

Pass a JSON path to the checker to verify a copy. It checks the frozen digest after normalizing whitespace and object key order. Missing, duplicate, extra or changed fields fail. A successful check establishes only that the selection matches v1. Record the version with each future capture.

Use archived MapComposeMP baselines only for matched historical scenarios. Use standalone fixtures for Android API 29, rotation and Mir-only scenes. Record unsupported cases with a reason and unavailable measurements as null. Keep missing evidence pending.

- Replay three 60-second runs **each** for cold and warm caches per backend and supported refresh rate. Match inputs, viewport, density, build mode and thermal conditions. Report each backend and rate separately.
- Record timestamp sources and clock alignment. Measure nearest-rank frame intervals, missed deadlines and longest stall from actual presentations. Pair each input with its first corresponding presentation. For the API 29 sample, use 60 Hz, measure cold launch to first presentation and override only p95 input latency. Keep the standard p99 and pacing limits.
- Measure marker displacement in presented pixels for each motion separately and all three together. Compare deterministic captures channel by channel and inspect seams and discontinuities. Apply the same pacing limits during scripted geometry navigation, picking and updates.
- Record CPU and GPU allocation peaks, retained growth across open/close cycles and backend upload counters. Compare compressed sizes of matched release artifacts per ABI. Count idle submissions and measure incremental physical power against matched idle conditions.
- Inject recoverable loss during uploads. Time recovery to the first correct presentation, count retries and check for stale frames and lost logical state.

## Headless native tests

Use CMake 3.22 or later, Ninja and a C++20 compiler. Run from the Mir directory. The host tests link the static core and use an in-memory graphics implementation without a mobile SDK or GPU.

```sh
cmake -S . -B build/host -G Ninja -DCMAKE_BUILD_TYPE=Debug
cmake --build build/host
ctest --test-dir build/host --output-on-failure
```

### Visible tile planning

Pass [`planVisibleTiles`](native/include/mir/raster/tile_plan.hpp) one view per available source level, with its matrix, inclusive viewport in that level's tile grid and explicit canonical coverage rectangles. Empty coverage contributes no tiles. Start at the nearest available level, preferring the finer level on a tie. Descend until coverage fills the visible grid or the shared budget is exhausted. The first intersecting level supplies the main placements. Coarser fallback requests remain separate for clipping against ready tiles. A forced level must exist and disables descent. Use the raw address for placement and the canonical address for source reads. Dimensions include partial edge tiles.

Level selection inspects at most 64 entries. Set `maxWork` to bound the number of rectangles and tile candidates examined, including misses, repeated worlds and overlaps. Set `maxTiles` to bound distinct placements. A truncated plan covers only a prefix in rectangle order, visiting each column from top to bottom. Put the most important rectangles first.

### Raster replacement transitions

Use one [TileTransition](native/include/mir/raster/tile_transition.hpp) per layer region with aligned images of the same dimensions. Register each increasing request revision before dispatch and pass the same revision when the pixels arrive. Sample at the frame's elapsed time and apply layer opacity once when compositing the premultiplied RGBA8 output. Adaptive replacement retains up to one extra RGBA8 image per region and reuses that storage on retarget. Pass the available overlap allowance when accepting a replacement and release completed origins after sampling.

Instant mode displays each accepted image immediately. The explicit adaptive mode fades photos over 120 ms and labels over 48 ms to shorten the overlap between glyphs. An interrupted fade starts at the sampled displayed pixels and runs for half the normal duration. Both modes display the first image immediately and choose immediate replacement when the overlap allowance is insufficient.

The [host replay](native/tests/raster/tile_transition_test.cpp) runs the same timed photo-color and translucent glyph samples in both modes with the same allowance. It checks interruption pixels, final pixels, stale completions and overlap retention. The [simulator comparison](GRAPHICS.md#raster-transition-comparison) illustrates the label overlap. The content-only constructor applies the owner-approved defaults. Labels switch immediately. Photos fade for up to 120 ms when the overlap allowance permits. Pass the remaining budget to each replacement.

### Native session lifetime

Create, attach, detach, revise and destroy a session on its owner thread. A detached session keeps its source. Carry the original work stamp into every async result and recheck it on the owner thread before use. Source changes invalidate reads even when an earlier revision number returns.

A read token represents one outstanding source access. Complete it on a worker after the last access or release its last copy. Cancellation requests must be nonthrowing and safe to acknowledge inline. Closing waits for workers and in-flight cancellation callbacks before freeing the source. Never strand an unfinished token or a completion task on the thread waiting in close.

### Tile requests

Keep one [TileRequests](native/include/mir/raster/tile_requests.hpp) per session on its owner thread. Call `update` with the original work stamp and the current frame's missing tiles. Use a stable layer ID, level and canonical source coordinates for each key. Supply wrapped display offsets and camera motion in the same coordinate system. Positive dot products qualify for prefetch. Uncovered tiles precede visible detail, then prefetch, with input order breaking ties. Submit deferred misses again on the next update.

Move each `next()` read to a worker. Poll `cancelled()` and call `complete()` after the last source access, before posting the completion with the bytes. On the owner, call `accept` once per completion, including cancellations. Use the bytes only when it returns true. Dropping a worker or its completion abandons delivery. The queue limit covers waiting keys. Cancelled reads retain their concurrency and prefetch slots until acknowledged or abandoned.

### C ABI

Include [mir/mir.h](native/include/mir/core/mir.h) and link `mir_core` with the platform C++ runtime. Create a null-initialized session handle with `MIR_ABI_VERSION`. Submit layer revision changes in ordered batches. A rejected batch leaves the previous layer state intact. The caller owns surface tokens and input buffers. Use `mir_buffer_copy` for independent storage and release the returned handle once the final reader finishes. Use `mir_session_destroy(&session)` on the owner thread to close and clear a handle.

## Kotlin session API

The `:mir-core` module defines the [session API](mir-core/src/commonMain/kotlin/bes/max/mir/MirSession.kt). Call it on the creating thread with a confined coroutine dispatcher. Camera commands use viewport-center pixel offsets, positive clockwise rotation in degrees and nonnegative elapsed nanoseconds from a fixed monotonic clock origin. The driver applies one batch atomically. Use snapshots to recover current camera state if the single-consumer event channel drops older events.

Keep layer IDs stable. Provide a suspending byte source that cooperates with cancellation and moves blocking IO off the owner dispatcher. Replacement and close drain earlier reads. From the repository root run `./gradlew -p mir :mir-core:jvmTest --tests '*MirSessionTest'` to exercise this contract without a GPU.

See [mobile builds and linkage](MOBILE.md) for opt-in Android and iOS targets.

The [local plane](native/include/mir/camera/plane.hpp) stores each coordinate as a signed floor tile plus a fraction in [0, 1). Subtract tile indices before converting to floating point. Pixels per tile describe display scale independently of the source texture resolution. Level 63 supports the full nonnegative signed range for tile addresses. This does not extend geographic precision.

The C++ Session schedules frames on its owner thread. Recheck `nextWakeup(now)` after input, content or surface events and after `finishFrame`. An empty result lets the host sleep until another event. Pass monotonic time explicitly to `beginFrame` and finish the returned token when rendering completes. An animator can set its next sample with `setAnimationDeadline` or cancel it with `std::nullopt`. Detaching retires the outstanding token and clears pending work. Reattaching requests a fresh frame.

Use one immutable C camera snapshot per frame for projection and hit testing. Submit a batch to advance its revision once. Pan is in screen pixels and rotation and pinch preserve the world point under the supplied screen anchor. A rejected command leaves the previous snapshot unchanged.

See [graphics dependencies and checks](GRAPHICS.md) for the pinned bgfx sources and their notices.

## Vector tile decoding

Use `paths.renderOverview(style, step = 16)` for a 32 × 32 opaque child.
The worker uses the same 512 px rasterization, then averages complete blocks before
crossing the native boundary. Power-of-two reductions from 2 through 64 preserve the
reference stroke widths and rounding. The rasterizer combines four sample rows at a time and blends only the horizontal interval touched by each paint. Budget 1 MiB for the temporary RGBA buffer per concurrent overview worker plus the scan edges and a 1 KiB coverage row. The overview JNI entry point is separate from the original full-size renderer.
See [VectorMeshTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorMeshTest.kt)
and the [C contract](native/include/mir/vector/vector.h).

For paired rendering on Android bgfx, pass one pane's draw list and the full surface dimensions to `MirBgfxAndroidNative.pairedFrame`. The [native example](native/tests/graphics/bgfx/bgfx_raster_test.cpp) calls `mir_bgfx_raster_pair` with a full-surface clip. The first pane uses textures. The second uses available indexed geometry and falls back per draw. Both panes share one frame submission. Halve the longer axis with integer division (height for squares) and place the second pane against the far edge.

The internal [GeometryTile](native/src/vector/geometry_tile.hpp) owns immutable MVT layers, properties and paths. A layer index and feature ordinal identify a feature within that tile, even when source IDs repeat or are missing. Borrowed views expire with the owner. Its charge includes the owner and decoded storage. The C path bridge creates one owner per call. Native consumers can extract contours in different layer orders from a retained tile. The internal [geometry cache](native/src/vector/geometry_cache.hpp) separates source revision and geometry variant from the device generation. A render owner supplies monotonically increasing submission and completion fences, drains the old device before reset and charges staging and GPU payloads separately. Trimming hides live entries immediately and frees them after completion. The mobile viewer still uses the per-call bridge.

Use [decodeVectorPaths](mir-core/src/commonMain/kotlin/bes/max/mir/VectorPaths.kt) on a worker for dense tiles. The path API accepts 2 MiB of raw or gzip MVT (same expanded limit), up to 64 distinct layer names, a 20 MiB native decode budget and 1,048,576 output floats. Coordinates include buffers up to eight tile widths. Clip at display time. Use nonzero winding and close polygon rings. The [executable example](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorMeshTest.kt) covers layer order, coordinates, malformed input and high compression.

[Indexed vector rendering](native/include/mir/vector/vector.h) is optional. On a worker, use `paths.indexed(style, scale, x, y)` with the same child and paints as `paths.renderRgba`. Attach the returned bytes to the matching `TextureImage`. A null result keeps the raster texture. A native bgfx client uploads the texture first and immediately attaches the packed geometry to its slot with [mir_bgfx_indexed_upload](native/include/mir/graphics/bgfx/bgfx_raster.h). Slot replacement invalidates attached geometry. Only opaque full-image draws with supported placement use it. Cropped draws, atlas quadrants and fades retain the original sampling path. The [example](native/tests/graphics/bgfx/bgfx_raster_test.cpp) tests mixed ordering, split comparison and lifecycle. The counters cover logical payload bytes. They exclude driver overhead. A multisampled target is required for hardware MSAA.

[Indexed roads](native/src/vector/indexed_roads.hpp) use opaque segments with round ends. The worker expands strokes on the same 512-pixel child grid as the CPU painter. The [road tests](native/tests/graphics/bgfx/bgfx_roads_test.cpp) exercise overlap, scale and rotation. The [worker test](native/tests/vector/indexed_tile_test.cpp) checks packing and compares coverage. Background, fills and strokes form an atomic tile. Do not retain a partial result when a limit is exceeded.

For typed properties and point geometry use [decodeVectorFeatures](mir-core/src/commonMain/kotlin/bes/max/mir/VectorFeatureData.kt). Decode once on a worker. The metadata buffer is capped at 8 MiB and the result at an estimated 20 MiB per tile. A null result allows a retry with plain contours. A missing ID is valid. Use feature identity within the retained tile for selection.

```kotlin
val tile = requireNotNull(decodeVectorFeatures(bytes, listOf("transportation")))
val road = VectorRule(
    VectorPaint("transportation", 0xff225588.toInt(), 3.0),
    VectorFilter.Equal("class", VectorValue.Text("primary")),
    width = VectorWidth(10.0, 2.0, 16.0, 6.0),
)
val day = VectorFeatureStyle(-1, listOf(road))
val night = day.recolor(0xff171717.toInt(), listOf(0xff97c9ff.toInt()))
val drawing = tile.evaluate(day.interpolate(night, 0.5), 14.0)
val rgba = requireNotNull(drawing.renderRgba())
```

Submit the pixels or use `drawing.contours()` with the returned style for indexed packing. Keep a single `VectorPresentation` per renderer. After confirmation of a full 512 × 512 tile, call `presentation.present(frame, listOf(VectorPlacement(drawing, 0.0, 0.0, 512.0, 0.0, 0.0, 512.0)))`. Pass the same increasing frame ID to `presentation.query(frame, x, y, setOf("transportation"))`. Use the original tile basis with normalized clip bounds and child scale for cropped fragments. Clear with a newer empty presentation. The [style tests](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorFeaturesTest.kt) cover typed filters and highlighting. The [query examples](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorPresentationTest.kt) cover rotation, holes and stale frames.

For point symbols, implement [PoiSymbol](mir-core/src/commonMain/kotlin/bes/max/mir/graphics/PoiGrid.kt) on your own objects. Map source properties to [StandardPoi](mir-core/src/commonMain/kotlin/bes/max/mir/graphics/StandardPoi.kt) keys and filter with `StandardPoi.visible` at the camera zoom. Unknown keys are opt-in. Use `StandardPoi.pages()` once per owner, or provide [custom artwork](mir-core/src/commonMain/kotlin/bes/max/mir/graphics/PoiIconPages.kt) and your own visibility rules.

```kotlin
val grid = PoiGrid.forSpan(worldWidth, worldHeight)
val ordered = grid.order(points.filter { StandardPoi.visible(it.icon, zoom) })
val placed = pages.placePois(ordered, viewport.width, viewport.height, 24f, labels,
    project = { viewport.project(ScenePoint(it.x, it.y)) })
val draws = placed.poiDrawsByPage()
val hit = placed.asReversed().firstOrNull { it.contains(tapX, tapY) }?.poi
```

Cache the order while the grid and eligible data stay equal. For large inputs use `grid.prepare` and stream visible points into `PoiCandidates<MyPoint>(grid)` on overflow. Passing the same grid reserves spatial representatives in the 2,048-point result. Without a grid the sample uses priority and coordinate rank alone. An occupied icon cell skips further detailed collision checks in that cell. Submit the grouped `draws` from one placement after the labels and retain the accepted list with its frame for picking. A projection may return null to exclude an occluded anchor. Placement reserves visible label bounds and uses one icon size per call. Custom catalogs keep two recent pages between calls and share each touched page throughout a placement. The standard catalog keeps all four pages. See [placement tests](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/PoiLayoutTest.kt).

For connected text, pass the original layer order to `paths.namesForChild(scale, x, y, layers)`. See [child labels](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorNameTest.kt), [shaped runs](mir-compose/src/jvmTest/kotlin/bes/max/mir/compose/vector/CurvedVectorNameTest.kt) and [icon recycling](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/PoiIconPagesTest.kt).

Enable `decodeVectorPaths(bytes, layers, lineNames = true)` to receive named lines after point labels. The longest segment with its midpoint in the half-open tile supplies the anchor and normalized direction. Use the projected segment length to reject text that does not fit.

Snapshot ordered paints in [VectorStyle](mir-core/src/commonMain/kotlin/bes/max/mir/VectorStyle.kt). Pass `style.withVisibility("road", false)` to `paths.renderRgba(style)` to omit both road passes while retaining the decoded tile. The [example](mir-core/src/commonTest/kotlin/bes/max/mir/VectorStyleTest.kt) restores the original paint order.

Call `paths.renderRgba(paints, background, scale, x, y)` to draw a child tile on a worker. The [example](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorMeshTest.kt) uses ordered opaque strokes. The CPU scan converter produces a 512 × 512 RGBA8 image with 4 × 4 coverage samples, nonzero polygon winding and round caps and joins. The per-call budgets are two million edge crossings and 32 million covered subsamples across paints. Invalid styles and exhausted budgets return null. The caller retains the contours for fallback.

```kotlin
val paths = requireNotNull(decodeVectorPaths(bytes, listOf("water", "transportation")))
paths.forEachPath { layer, polygon, start, count ->
    val points = List(count) { i -> paths.x(start + i) to paths.y(start + i) }
    println("Layer $layer, closed=$polygon, points=$points")
}
```

Call [decodeVectorTile](mir-core/src/commonMain/kotlin/bes/max/mir/VectorMesh.kt) on a worker with up to 1 MiB of raw or gzip MVT. Supply ordered fills and strokes after evaluating zoom. A null width selects fill. A line width uses tile pixels. Read each triangle's three corners and multiply coverage by the paint alpha. The bridge rejects the whole tile on unsupported geometry, including individual shapes above 512 points. Keep the last complete frame on failure. The [mobile example](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorMeshTest.kt) runs against JNI and Kotlin/Native.


Build one [VectorTileBatch](mir-core/src/commonMain/kotlin/bes/max/mir/VectorTileBatch.kt) per decoded mesh. Pass top-left, top-right and bottom-left pixel corners to `project`. The output uses one textured quad per visible triangle with the final corner repeated. A bounded cache shares up to 64 solid RGB textures across tiles. Fill and stroke alpha travel with the draw. Keep the same batch while the camera moves. Count the resulting quads and distinct textures against the same submission budget as raster and symbols.

The [point name bridge](native/include/mir/vector/vector.h) retains the first point of each named point feature in the half-open tile. The first 64 names of up to 255 UTF-8 bytes each are returned through `VectorMesh.names` as normalized anchors. Kotlin ignores blank and control-containing names. Call [vectorNameTexture](mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/VectorLabel.kt) on the text measurer's owner thread to shape a whole name with a white halo, then cache the returned premultiplied texture. Examples cover [ownership and UTF-8](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/VectorMeshTest.kt) and [texture output](mir-compose/src/jvmTest/kotlin/bes/max/mir/compose/vector/VectorLabelTest.kt).

The internal [offline scene](native/src/vector/offline_scene.hpp) reads one trusted local asset path and ordered typed rules supplied by the host. It returns geometry grouped by paint in style order. See the [cold-open fixture](native/tests/vector/offline_scene_test.cpp). The Bmaps viewer uses the corresponding in-memory decode path for local vector packages.

The [offline reader](native/src/vector/offline_tile.hpp) accepts raw PBF or a single gzip member with verified checksum. Both compressed and expanded inputs must fit the encoded byte limit. See [offline fixtures](native/tests/vector/offline_tile_test.cpp).

The internal [MVT decoder](native/src/vector/mvt.hpp) accepts one uncompressed [MVT 2.1](https://github.com/mapbox/vector-tile-spec/tree/master/2.1) protobuf payload. It owns the decoded feature attributes, tile-local integer coordinates and path offsets. Polygon rings close implicitly. Keep coordinates outside the extent for clipping. Validate geometry commands and winding order here. Topology checks and triangulation belong to the geometry stage.

The caller supplies the same `TileDecodeLimits` byte limits used for raster input. The decoder charges growing arrays, temporary geometry words and strings cumulatively, including previous capacities. The persistent cache charge separately counts retained arrays and string capacities. Both budgets exclude allocator metadata. A rejected tile returns a status with no layers. The [host fixtures](native/tests/vector/mvt_test.cpp) run as `mir_mvt_test`. The [vector pipeline](native/src/vector/mvt_pipeline.hpp) appends canonical tile requests to the shared frame demand. Preserve raw placements to project coordinates with the camera at each source level. Complete source access before decoding owned bytes. The session owner accepts current completions once and reserves decoded, staging and GPU bytes in the shared tile cache. Apply eviction records before allocating upload buffers and unpin each entry after use. The [pipeline fixtures](native/tests/vector/mvt_pipeline_test.cpp) exercise mixed demand, wrapped copies, cancellation and cache pressure. Connecting this scheduler to a mobile vector source is pending.

The [mesh builder](native/src/vector/mvt_mesh.hpp) accepts ordered polygon and line draws for one source extent. It scales tile coordinates to local pixels, then clips fills and expanded strokes to the tile. Use unique draw IDs across batches. Open lines have butt caps and bevel joins. Each shape supports up to 512 points with simple disjoint polygon boundaries. Batches split between features at 1,024 points and share point, edge-test and triangle limits. Strict batches fail atomically. Supply a skipped-ID list to isolate unsupported shapes. Exhausting the shared budget still fails the batch. See [mesh examples and tests](native/tests/vector/mvt_mesh_test.cpp).

The [style evaluator](native/src/vector/mvt_style.hpp) takes typed rules in [MapLibre layer order](https://maplibre.org/maplibre-style-spec/layers/). It supports fill and line, source-layer selection, inclusive minimum and exclusive maximum zoom, `has` and equality on feature properties, constant ARGB colors and opacity, and [linear interpolation](https://maplibre.org/maplibre-style-spec/expressions/#interpolate) of line width at fractional zoom. Open strokes use bevel joins and butt caps. The caller retains the feature storage, supplies distinct ID ranges and merges outputs by rule index. Invalid or unsupported rules return an index and no draws. See [examples](native/tests/vector/mvt_style_test.cpp). This API does not parse JSON.

The [Compose label shaper](mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/VectorLabel.kt) measures a complete single-line string at physical pixel size with content-based direction. It produces a white premultiplied RGBA mask and baseline. [JVM tests](mir-compose/src/jvmTest/kotlin/bes/max/mir/compose/vector/VectorLabelTest.kt) use the host Skiko runtime. The [native atlas](native/src/vector/glyph_atlas.hpp) uses a preallocated RGBA page with rectangular cells and one texel of padding per side. Clear each recycled cell before drawing into it. Budget the whole page once and set the image queue slot limit to the number of cells. [Atlas tests](native/tests/vector/glyph_atlas_test.cpp) exercise repeat requests, eviction and deferred reuse after a GPU submission. The mobile viewer packs shaped runs into immutable texture pages. Each TexturedQuad can supply eight normalized UV values in corner order. For a continuous image with a reduced preview, set `quadrantAtlas = false` so both resolutions sample the same UV region. Keep the default for independently sampled 2 × 2 tile pages, which require full-image UVs. The mutable native glyph atlas is exercised separately on the host.

[Label placement](native/src/vector/label_layout.hpp) takes fresh screen rectangles for the whole viewport. Higher priority wins. At equal priority, previous labels and their previous source placement win ties before stable identity. World copies are independent. An empty frame retains tie-breaking history for one frame without drawing stale positions. Reset the layout on scene replacement. Candidate and collision work limits leave previous state untouched on failure. See the [camera replay](native/tests/vector/label_layout_test.cpp).

[Vector fragments](native/src/vector/vector_fragments.hpp) use the raster fallback planner’s disjoint coverage. Clip geometry to each fragment in source pixels and use its half-open level-52 bounds to select point anchors. Project shared corners with the same camera level and transform. The [fragment replay](native/tests/vector/vector_fragments_test.cpp) checks mixed-level area and edge equality through rotation and zoom.

[Hybrid frames](native/src/vector/hybrid_frame.hpp) append texture quads, transformed mesh triangles and label quads in caller order. Supply a resident color slot for each paint and an ID offset for each scene. A missing color rejects the whole layer. For mixed levels pass source bounds and shared projected corners as the fragment projection. Geometry uses the same quantized coordinates for drawing and picking. Interactive image hits cover the quad. Retain the last presented frame for picks. The [host replay](native/tests/vector/hybrid_frame_test.cpp) tests ordering and hit positions before GPU submission.

## Raster cartography

[TileMatrix](native/include/mir/cartography/cartography.hpp) describes one source level. Image inputs use pixels from the top left. Web Mercator uses longitude and latitude in degrees at levels 0 through 52. Forward projection clamps valid polar latitudes. Geographic lookup rejects positions beyond the Mercator cutoff. In a bounded world the eastern and southern endpoints select the last tile. Horizontal wrapping maps the eastern seam to the first column. Plane queries use half-open extents. Check coverage after wrapping and use the actual dimensions of partial image tiles.

### Raster pipeline

[CameraMotion](native/include/mir/camera/camera_motion.hpp) takes monotonic nanoseconds. Sample the trajectory before taking over a flight or fling. A gesture cancels follow until an explicit follow command enables it again.

Plan the viewport with explicit source levels and coverage. Keep the revision and session token with each request through read, decode and upload. Discard superseded work before publication. The decoder accepts non-interlaced 8-bit RGB and RGBA PNGs. Budget temporary PNG and zlib storage separately from retained tiles. Charge both versions while replacing a texture.

For each layer, draw the ready tile or cover disjoint pieces with cached descendants and ancestors. Transparent texels count as covered. Extend tile borders with available neighbors before filtering. Interpolate premultiplied samples within one layer, apply its opacity once and draw layers in order. The bgfx probe uses a single primary surface and fixed texture slots.

For independent opaque fallback tiles, use `TextureSlotCache.stageTiles(frame)` and order the backdrop by coverage priority. Mandatory draws and admitted outgoing images keep their slots. A tile that cannot fit leaves room for later tiles, including resident ones. Use `stage(frame)` for atomic backdrops. Both methods keep translucent backdrops together. The [executable example](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/TileBackdropTest.kt) covers both limits and render submission.

The host gate exercises delayed completion and cache pressure. The mobile raster probe uses a fixed set of textures and exercises sampling, composition and camera motion. It does not measure continuous tile streaming.

After [exporting the fixtures](#raster-comparison-fixtures), run the focused replay from the repository root.

```sh
cmake -S mir -B /tmp/mir-raster -G Ninja -DCMAKE_BUILD_TYPE=Debug -DMIR_REQUIRE_RASTER_GATE=ON -DMIR_FIXTURES=/tmp/mir-raster-fixtures
cmake --build /tmp/mir-raster --target mir_raster_gate_test mir_raster_sample_test
ctest --test-dir /tmp/mir-raster --no-tests=error --output-on-failure -R '^mir_raster_(gate|sample)_test$'
```

## Native symbol batches

Use [SymbolStore](native/include/mir/markers/symbols.hpp) on one owner thread. Supply inserts, complete replacements and removals to `apply`. A symbol ID may occur once in the entire call. Inserts require new IDs. Replacements and removals require existing IDs. Invalid batches leave all symbols unchanged. A successful call returns the number of records that changed. An identical update counts as zero.

The split-plane position and pose can change without changing the artwork ID or revision. Scale must be finite and nonnegative, rotation finite and alpha in [0, 1]. Visit in ascending z order with ascending ID as the tie breaker. Keep the store fixed during traversal. Copy the values needed by a frame before removing symbols.

## Animated symbol frames

Use [SymbolLayer](native/include/mir/markers/symbol_frame.hpp) on the owner thread. Supply complete records to `apply`. A successful replacement cancels motion for that ID, even when it repeats the destination. Use `animate` to change position, scale, clockwise rotation or alpha without replacing artwork. [SymbolMotion](native/include/mir/markers/symbol_motion.hpp) samples the current pose before retargeting. Its smoothstep interpolation takes the shortest turn. Zero duration snaps to the target. Commands and samples use one monotonic nanosecond clock. For batched host input, use `animateFromInput` to start at the later of event time and the last layer time. Direct commands reject time reversal.

Call `sample` once for a frame with its surface generation, increasing submission revision, camera, viewport size in physical pixels and a geometry resolver. Keep the resolver read-only. It returns a finite local rectangle relative to the anchor. The top and left edges are inclusive. Positions follow the camera while marker rotation is screen-relative. Draw the returned snapshot in order using each item's `project` transform. Retain the same snapshot for picking. A later update or removal cannot change it.

Use one bounded `SymbolHistory` per renderer owner. Attach a fresh increasing generation after each surface replacement. Submit the snapshot only after the backend accepts it. Deliver [presentation evidence](GRAPHICS.md#frame-identity-and-confirmation) on the owner thread.

| Event | Effect on selection |
| --- | --- |
| `confirm(key)` | Advances the last confirmed frame. Late confirmations cannot rewind selection. |
| `dropped(key)` | The frame was never shown. Remove it and retain the prior display if available. |
| `lost(key)` | Presentation is unknown. Invalidate older display evidence until a newer confirmation arrives. |
| Eviction or detach | An evicted snapshot cannot be picked. Detach invalidates the entire generation. |

`pick(generation, point)` defaults to `PickPolicy::Strict`. It tests the most recently confirmed snapshot, even while a newer submission is pending. Pass `PickPolicy::Approximate` explicitly to query the latest submitted snapshot of the current generation. Its result always has `confirmed == false`. An unavailable snapshot returns no result. A miss returns the frame key and an empty hit. Overlaps resolve from front to back by inverse-transforming the point into each local rectangle. A pick refers to the displayed or submitted ID at that time. Check that the ID still exists before editing it.

## Marker image residency

Use [MarkerImages](native/include/mir/markers/marker_images.hpp) on the renderer owner thread. Supply all visible requests in draw order with one current revision per image ID. Equal ID, revision and pixel dimensions share a texture. Pose and corner radius are independent of this key. Higher priorities take precedence. At equal priority the scheduler preserves visible residents before new misses.

Attach a fresh generation and reserve an increasing submission serial for each frame. Render a placeholder wherever the returned slot is empty. Deliver each job exactly once with tightly packed RGBA8 or an empty span on cancellation or failure. A cancelled job keeps its reservation until that callback. The limits account for pending and decoded pixel storage, texture bytes and counts, and uploads per frame. Caller buffers and backend staging are separate.

Advance `complete` only with evidence that the GPU has finished all work through that serial. A display timestamp or swap return cannot establish this. Detach retires the generation. Drain callbacks and GPU work before destroying the cache and its backend. A backend without completion fences must retain used slots until a verified drain or device teardown.

## Photo stacks

[PhotoStack](native/include/mir/markers/photo_stack.hpp) retains up to eight visible entries in back-to-front order. Supply stable photo IDs and shared artwork revisions to `update`. Retargeting starts from the current local pose. A selected ID survives reordering outside the visible prefix until removed. `sample` resolves each visible artwork once, preserves the silhouette while loading and returns bounds and a back-to-front draw list. Pick the same frame in reverse order. Hidden parents issue no image requests. Resolve each PhotoTexture from one MarkerImages frame. Bind the retained slot with its matching region or use the placeholder for a missing slot. Keep that serial pinned until GPU completion. The native stack is host-tested only.

## Declarative artwork

The optional `mir-sample` Compose adapter records drawn content once per `MarkerArtworkKey` into premultiplied sRGB RGBA8. Include size in the key and bump the revision on visual changes. Keep pose outside the composition. Confine `MarkerArtworkRecorder` to the UI thread, copy the pixels in its upload callback and advance requestGeneration on a renderer miss after pixel eviction. Do not retry on every eviction, which can thrash under pressure. Its byte and entry limits cover retained pixels. Allow temporary space for readback. The callback is an integration point for a renderer.

## Interaction handoff

Use one `MarkerHandoffState` per surface generation. Select a current hit and feed same-policy motion samples. Strict mode requires confirmation. Approximation requires explicit opt-in. Render moving artwork with the map while `showGpuPreview` is true. `MarkerHandoffHost` promotes one settled target on the next frame after successful panel placement and keeps one focusable action across the switch. Invalidate stale selections on removal and detach on surface loss. In [Marker Lab](GRAPHICS.md#marker-lab) choose Handoff and tap the fixed panel to save. The lab uses a Compose beacon to exercise the ownership protocol.

## Track blocks

Append split-plane points to [TrackBlocks](native/include/mir/geometry/track_blocks.hpp). Mark the first point after a break with `startsSegment`. Snapshots share sealed 512-point blocks and preserve the open tail. `strokeTrack` culls blocks, follows incoming edges across block boundaries and emits clipped bevel geometry. The sample accepts at most 10,922 triangles per frame.

Prepare a `MeasuredTrack` once per snapshot. [clipTrack](native/include/mir/geometry/track_clip.hpp) emits visible centerline edges with original vertex and edge indices, interpolation fractions and cumulative plane distances. The edge index includes zero-length edges but excludes breaks. Coincident points preserve source indices and never produce dots. A break preserves cumulative distance. The [clipping example](native/tests/geometry/track_clip_test.cpp) covers rotation, padding, breaks and an incoming edge from a culled block.

[rasterTrack](native/include/mir/geometry/track_raster.hpp) is the CPU reference for round strokes. Draw into caller-owned premultiplied RGBA8 pixels in layer order. The [solid stroke example](native/tests/geometry/track_raster_test.cpp) shows source-over with translucent strokes. Each call unions 8×8 sample masks across the path before blending. The default 16 MiB mask budget covers 8,192 touched 16×16 blocks for solid color, excluding dictionary overhead. When a full mask exceeds the budget, the reference repeats clipping in horizontal bands if one complete block row fits. Otherwise the draw fails with the target unchanged.

For a [gradient](native/include/mir/geometry/track_gradient.hpp), pass borrowed stops and source values as in the [camera example](native/tests/geometry/track_gradient_test.cpp). Sampling follows the [styled path](GUIDE.md#styled-paths) rules. At overlaps the nearest contributing edge to the pixel center supplies one color for the union of covered samples. Edges with zero alpha at that pixel contribute neither coverage nor color. Later edges win ties. Per-pixel distance and color count against the mask budget.

Prepare [TrackDetail](native/include/mir/geometry/track_detail.hpp) per geometry, selected channel and tolerance. Divide the desired screen error by the maximum scale for that detail. Vertex error is measured in channel units at the projected position on a candidate chord. Missing vertex values keep their adjacent edges. Edge channels only merge equal values. Pass the reduced path and matching values to the rasterizer. Use `source(i)` for the original point, edge offset and distance at retained vertex `i`. The [long track example](native/tests/geometry/track_detail_test.cpp) checks a narrow measurement peak on a straight path.

For path-only picking, begin a [TrackFrame](native/include/mir/geometry/track_pick.hpp) with a fresh generation and revision pair, a target and a separate ID budget of four bytes per pixel. Bind the frame camera at construction or on the first successful draw. Subsequent draws must match the projection, including animation caches. Map each logical path to a stable nonzero ID. Draw in layer order and keep the result of `finish()` with the submitted frame. Only query that snapshot with the matching confirmed key for the same renderer owner. Discard it on surface retirement. Each contributing pixel selects the topmost path with nonzero quantized alpha. See the [overlap and frame example](native/tests/geometry/track_pick_test.cpp).

For animated solid strokes, prepare [TrackAnimation](native/include/mir/geometry/track_animation.hpp) once per path, detail, camera, target size and width. Pass a new `TrackPhase` to `rasterTrack` or `TrackFrame::draw` each frame. Lengths and offset are in pixels along the original cumulative path, including when a simplified chord spans multiple source edges. Reveal ranges from zero to one. The [animation example](native/tests/geometry/track_animation_test.cpp) tests gaps, negative offsets and phase reuse.

Use the [motion sample](GRAPHICS.md#marker-image-clipping) with `track` in place of `clips`.

## Clipped polygons

Build a [PolygonMesh](native/include/mir/geometry/polygon.hpp) from back-to-front local pixel rings with unique feature IDs. Simple disjoint contours can nest with either winding. The default even-odd fill precedes its centered bevel stroke. Set `Polygon::nonzeroFill` for directed contours whose winding must be accumulated. Keep the same `forRaster()` result for drawing and picking to exclude collapsed triangles and zero RGBA8 opacity. Invalid input or budget overflow rejects the batch. Limits include 512 input points per polygon, 1,024 per batch, 8,192 rows and 32,768 triangles. The default batch also permits 1,048,576 stroke edge pairs and band edge visits combined.

Use the [motion sample](GRAPHICS.md#marker-image-clipping) with `polygon` in place of `clips`.

## Planar clustering

Use `MirClusterIndex` with the native library on Android, iOS or a JNI-enabled JVM. Replace the catalog with unique IDs and finite plane coordinates. Group IDs partition the catalog. Set `clusterable = false` for independent objects or draw a frequently moving cursor separately. Pass the selected ID, plane window, units per pixel on each axis and maximum cluster diameter in pixels to `query`. Resolve node keys through `members` before issuing another query or replacing the catalog. Close the index when the scene ends. Keep expensive catalog operations off the UI thread.

`ClusterExpansionPolicy` chooses camera focus, spider positions or a list. `ClusterLodPolicy` supports hysteresis and manual overrides. `ClusterTransition` interpolates display poses with a caller-provided clock. Pass `animateExits = false` to `retarget` when only current markers should be drawn. Keep source coordinates and IDs unchanged for selection and editing.

## Standalone scene API

Prefer [ordered layer nodes](GUIDE.md#layers) in new code. The flat replacement API remains available for existing consumers.

Use `mir-core` for the display model. A single owner calls `MirScene.replace` with layers in paint order. Layer IDs are unique, object IDs are unique across layers and the prefix `@mir:group:` is reserved. The scene copies lists and image maps. Share immutable straight-alpha RGBA8 `SceneImage` instances. A rejected update leaves the last scene intact.

Create a `SceneViewport` with a camera in your own world units and dimensions in physical pixels. Gesture anchors are relative to the center. Projected points and `frame.pick` use absolute top-left pixels. Present and pick the same frame. Pass the selected object ID to `frame` to keep it separate. The optional world-aligned grid sized in screen pixels groups markers within a layer and group, with the first marker supplying the artwork. A null group opts out. Override detail per marker or provide images keyed by automatic LOD. Use the indexed cluster API for large datasets. The display model projects every submitted object.

The default profile includes `mir-compose` on JVM, Android and iOS. `MirSceneCanvas` fits the frame into the available bounds. Supply the map or photograph as background and optional keyed Compose content for individual markers. The marker bitmap defines the hit mask even with custom content. The [standalone examples](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/MirSceneCanvasTest.kt) compile without Bmaps.

## Scene motion

Use one monotonic nanosecond clock per scene. In Kotlin, call `SceneTimeline.animate` for a stable ID and `sample` on a fresh base frame. Marker poses translate in world units, rotate by the shortest turn, scale, pulse and fade. A path uses opacity and arc-length reveal. A partial polygon draws as an open stroke. For a crossfade, set the new bitmap on the base marker, supply the outgoing bitmap as `previousImage` and animate to `imageMix = 1.0`. Reversing the blend preserves both image weights when the new base frame is sampled. Switching to a third bitmap restarts from the dominant image. Only two images draw in any one frame. Retargeting samples the current channels. Cancel freezes them and remove releases the track. Request frames only while `running` returns true. Reduced motion commits the target immediately.

C++ callers can use `SceneMotion`, `SymbolLayer::transition` and the track reveal helper. A native blend retains at most four concurrent artwork revisions and rejects a fifth until the current transition finishes. Its source-over approximation is exact on overlapping opaque pixels. Transparent regions may differ from the isolated additive blend in Compose. These APIs do not select a graphics backend.

## Streaming tiles

The experimental `bes.max.mir.tiles` API uses local world coordinates and absolute Long addresses.
Declare increasing level IDs with decreasing world units per pixel. Coverage is a union of
half-open world rectangles. Empty coverage requests nothing. For example,
`TileLevel(9, 1000, 777, 256, 128, 1.0)` ends with a 232 by 9 tile at `TileAddress(9, 3, 6)`.
The native [fragment planner](native/include/mir/tiles/plan.h) clips against actual edges,
deduplicates coverage and tests rotated view visibility under a work ceiling. The Kotlin
adapter ranks declared levels by log density and retains a 0.15 octave hysteresis advantage.
See the [implementation sequence](https://github.com/besmax/Bmaps/blob/889feedf9b739046159e23eab441c8c2f64ad46c/docs/plans/MIR_TILE_STREAMING.md#delivery-and-exit-tests).

Open one `openTileStream(owner, limits, requestFrame)` per view on a confined dispatcher.
Replace immutable layer registrations, compose their placement order, then update with a
positive surface generation. Post ticks from the callback. Borrow with acquire and always
finish that exact frame synchronously. Finish before suspending the surface, then increase
the generation on reattachment. Close drains workers. Only the host disposes readers.
Readers switch dispatcher for blocking IO. Painters run on Default. Both must honor their
allocation bounds and propagate cancellation. Only a read returning Missing denotes absence.
Use retryFailed for other failures. Replacing a reader discards its cache. A paint revision
change preserves encoded data. Candidate descriptions stay in the bounded plan, with no
separate waiting coroutine queue. Run the JNI contract examples in
[TileStreamLifetimeTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamLifetimeTest.kt).

Use `rgbaTilePainter()` for packed premultiplied RGBA8. Smaller targets integrate pixel area
over the same footprint. Custom painters receive actual edge sizes. Admission tries coarser
declared levels before reducing the selected tiles and grouping aligned neighbors. Forced
levels still permit reduction. Packed pages reserve space in addition to the member images.
They appear after all demanded members settle. Missing members stay transparent and failed
ones can be retried independently. The [image tests](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamImageTest.kt)
exercise a 33 by 34 tile overview, a thin stroke and partial page recovery.

One fully opaque layer fades arriving opaque images from 12% over 120 ms using smoothstep. Custom adapters can use `tileArrivalOpacity(elapsedNanos)` on the same frame clock. Submitted
transitions request another tick. Dropped submissions do not advance the display loop.
Compatible settled opaque content can remain behind incoming cells within the frame
and decoded budgets. Transparent or stacked layers switch without fading. A lost
context requires suspension before reuse. See [frame tests](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamPresentationTest.kt).

[Managed and Compose examples](COOKBOOK.md#stream-a-raster-and-a-styled-vector-layer)
use the same stream. The built-in raster source accepts raw premultiplied RGBA8. Pass a
custom painter for encoded PNG or JPEG with host-enforced decode limits. The built-in
vector source evaluates a supplied MVT schema and style at the level ID, paints a 512 px
reference tile, then filters it. Its 128 MiB scratch reservation is a conservative policy
estimate, not measured peak memory. This path does not replace Bmaps label or picking logic.

Page assembly runs on workers within the painter and scratch ceilings. A page is reused
while its registration, members, target sizes and coverage match. Partial edges with a
different sample pitch use a separate UV transform. Fallback uses compatible submitted
regions within remaining frame headroom. The [regression tests](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamReviewTest.kt)
also drain all 1,122 addresses through a single waiting slot. The C ABI currently covers
visibility and clipping. Kotlin owns level ranking, admission, scheduling and fallback.
The owner must supply a confined dispatcher. Standard Default and Unconfined are rejected,
but custom dispatcher confinement is a caller precondition.

## Shared tile capacity

The [native capacity policy](native/include/mir/tiles/capacity.hpp) is an isolated experiment. Its host test is `mir_capacity_test`. An owner supplies demand, hard limits, first useful coverage and comparable active windows. A zero target means pause dispatch. The Kotlin budget accepts positive limits only. No stream automatically applies these decisions.

For startup only, call `TilePreparationRamp` from the serialized owner with the native runtime loaded. The first useful completion allows a bounded increase. Report zero when the queue drains. In this example the host owns a pool of four and suspends dispatch on zero.

```kotlin
val startup = TilePreparationRamp(maximum = 4)
val capacity = TileWorkBudget(reads = 4, painters = 2)
suspend fun updateCapacity(pending: Int, useful: Boolean): Boolean {
    val target = startup.update(pending, useful)
    if (target == 0) return false
    capacity.resize(reads = 4, painters = target)
    return true
}
```

For continuous feedback, keep the same ramp through idle to retain its cooldown. Feed one sample per complete active interval, for example `startup.feedback(pending, limit = 3, window = true, saturated = true, benefit = false, pressure = true)`. Apply the result before admitting work. A resource ceiling applies to that call. Reapply current ceilings on every dispatch. Missing pacing evidence cannot justify growth.

Use one experimental `TileWorkBudget` per resource pool and one client per competing loader. Source and preparation capacity are independent. Waiters rotate between clients in FIFO order within each client. Cancellation removes a waiter or returns its granted slot after the operation exits. Pass the same budget to `openTileStream(owner, limits, budget) { generation -> postTick(generation) }` or `openMirRenderer(owner, limits, budget)`. Each stream gets a separate client. Pending calls keep their local slot and byte reservations. Page assembly and tile painting share preparation capacity. The original overloads use only local limits. The caller owns dispatchers, pending demand, memory limits and resource lifetime. Never nest operations on a budget. A permit covers the entire supplied block. Call `resize` within the original positive ceilings. Lower targets drain naturally and higher targets wake queued callers without a new viewport.

```kotlin
val budget = TileWorkBudget(reads = 4, painters = 2)
val pane = budget.client()
suspend fun reduceLoad() = budget.resize(reads = 2, painters = 1)
suspend fun prepare(reader: suspend () -> ByteArray, decode: (ByteArray) -> Int): Int {
    val bytes = pane.read { reader() }
    return pane.prepare { decode(bytes) }
}
```

[Executable examples](mir-core/src/commonTest/kotlin/bes/max/mir/tiles/TileWorkBudgetTest.kt) cover competing clients and cancellation before and after a grant.
