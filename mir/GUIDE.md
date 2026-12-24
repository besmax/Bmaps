# Mir developer guide

Build a map, a live navigator or an image inspector on the same two-dimensional plane. Start with a [working scene](#quick-start), choose a [cookbook recipe](COOKBOOK.md), or jump to [API stability](#api-stability).

## Run the Maven preview

Use the [supported toolchain](DISTRIBUTION.md#release-boundary), a local [rehearsal repository](DISTRIBUTION.md#local-rehearsal) and a copy of [examples/preview](examples/preview). Copy [LICENSE](LICENSE), [NOTICE](NOTICE), [commercial permissions](COMMERCIAL-LICENSE.md) and [third-party information](THIRD-PARTY-NOTICES.md) alongside its settings file. The example has its own catalog and settings. It needs no Bmaps files, source substitution, API key or remote tile service. Run these commands from the example root. Set `repo` to the absolute promoted Maven directory. This combined example configures mobile targets, so use macOS with Xcode and the Android SDK.

```sh
gradle -Pmir.repository="$repo" verifyPlane :android:assembleRelease
adb install -r android/build/outputs/apk/release/android-release.apk
adb shell am start -W org.example.mirpreview/.PreviewActivity
gradle -Pmir.repository="$repo" linkDebugExecutableIosSimulatorArm64 linkDebugExecutableIosArm64
xcrun simctl bootstatus "$udid" -b
python3 -B simulator.py "$repo" "$udid"
```

Select a single Android target with `ANDROID_SERIAL` and an ARM64 iPhone simulator from `xcrun simctl list devices available` with `udid`. The R8 build uses a debug key for local installation. The [simulator launcher](examples/preview/simulator.py) copies the terms from the matching interop KLIB. Keep the corresponding [notices](DISTRIBUTION.md#redistributing-binaries) in your own app.

The [JVM check](examples/preview/plane/src/jvmMain/kotlin/Plane.kt) resolves core alone. It verifies selection, projection and missing JNI. The mobile [screen](examples/preview/screen/Preview.kt) shows a [floor plan](examples/preview/src/commonMain/kotlin/FloorPlan.kt) in local pixels and a generated Mercator graticule. Tap the orange gate. It turns blue. Tap an empty room to clear selection. Tap the caption above the lower view to replace the native surface. The white grid and orange equator should return. The grid uses normalized world bounds and a single local RGBA tile. Supply your own reader for map imagery.

From the Mir root, run `python3 -B verification/check_android_preview.py` with adb and FFmpeg on PATH against the installed preview on an unlocked 720×1280 ARM64 emulator at 320 dpi in portrait. It checks both panels, selection, native restart and return from Home.

For a two-host check, build `:android:assembleDebug` with the same repository and install `android/build/outputs/apk/debug/android-debug.apk`. Run `python3 -B verification/check_android_handoff.py` from the Mir root on the same emulator. The debug activity keeps both parents attached. Space alternates their visibility. Each switch must produce a submission from the newly visible host and a visible grid and equator. To verify the host-specific pixels and recovery together, select a fresh 720×1280 Android emulator at 320 dpi with `ANDROID_SERIAL`. Run the following from the Mir root with both APKs built, before installing the preview.

```sh
apk=examples/preview/android/build/outputs/apk
python3 -B verification/check_android_recovery.py "$apk/debug/android-debug.apk" "$apk/release/android-release.apk"
```

The check requires adb, FFmpeg and two APKs signed with the same debug key. It checks every recorded switch interval and counts aligned RGB pixels. It rejects hidden-host submissions and checks that only the second host shows the magenta region. It writes failure markers to the debug preview, checks the GLES fallback and terminal stop, then replaces it with the R8 build and checks for a new frame. This simulates persistent evidence of failure. Actual driver crashes require separate device evidence.

For offline API reference, extract the preview version’s `mir-compose-0.1.0-alpha01-javadoc.jar` and open `index.html`. See [API stability](#api-stability) and [mobile tile surface](#mobile-tile-surface) before replacing a custom presenter.

## Quick start

From the Mir directory, use JDK 21 and Gradle 9.3.1. The first example runs on the JVM with no mobile SDK, GPU, tile service or Bmaps code.

```sh
gradle -Pmir.mobile=false :mir-core:jvmTest --tests 'bes.max.mir.cookbook.SceneCookbookTest.firstPin'
```

Open [SceneCookbookTest.kt](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). The example uses `bes.max.mir.*` and assertions from `kotlin.test`. One fully opaque blue texel supplies the artwork. Mir displays it as a 24-pixel square.

```kotlin
val image = SceneImage(1, 1, byteArrayOf(0, 90, -1, -1))
val pin = SceneMarker("gate", ScenePoint(4.0, 2.0), image, 24.0)
val scene = MirScene()
scene.replaceLayers(listOf(MarkerLayer("entrances", listOf(pin))))
val view = SceneViewport(Camera(0.0, 0.0, 2.0, 0.0), 400, 200)
val frame = scene.frame(view)
assertEquals("gate", frame.pick(ScenePoint(208.0, 104.0)))
assertNull(frame.pick(ScenePoint(10.0, 10.0)))
```

The screen center is (200, 100). At two pixels per world unit the pin is eight pixels right and four pixels down. To show it on screen, pass the same layers and viewport to [MirMap](#compose). For an independent Gradle project, follow [local publication](README.md#local-publication) and the [consumer build](verification/publication-consumer/build.gradle.kts). Check the [version catalog](gradle/libs.versions.toml) for the matching artifact version.

## Architecture

| Responsibility | Owner | Lifetime |
| --- | --- | --- |
| Source objects, selected ID, camera and user choices | Application | Keep across frames and surface replacement |
| Ordered layers and per-ID level of detail | [MirScene](mir-core/src/commonMain/kotlin/bes/max/mir/MirScene.kt) | One writer per scene |
| Projected draw order and hit testing | [SceneFrame](mir-core/src/commonMain/kotlin/bes/max/mir/SceneFrame.kt) | Hold the displayed snapshot until its replacement is presented |
| Declarative UI | [mir-compose](mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirSceneCanvas.kt) | Composition and keyed marker content |
| Native surface, camera batches and byte sources | [MirSession](mir-core/src/commonMain/kotlin/bes/max/mir/MirSession.kt) | Creating thread and its confined dispatcher |

The Kotlin scene can run entirely in memory. Rendering a scene through Compose does not open a native session. For an application that also owns a native surface, keep one authoritative camera and pass its values to each presenter. A camera request and a displayed frame can differ during a transition. See [frame confirmation](GRAPHICS.md#frame-identity-and-confirmation).

For a native session, attach a measured surface, submit valid batches and recover the current state from `snapshot()` if the event stream falls behind. Detach when the surface disappears. Close the session when the owner ends. A replacement surface may reuse the logical scene. Release separate indexes, animation tracks and application-owned readers at their own lifetime boundaries. See [Kotlin session ownership](README.md#kotlin-session-api) and [native session lifetime](README.md#native-session-lifetime).

## Coordinates

Choose one plane for all objects in a scene. Positive x points right and positive y points down. A photograph can use source pixels. A map can use projected tile units. Convert geographic inputs through a single projection before constructing scene points. Keep stored latitude and longitude separately for export.

| Value | Units and origin |
| --- | --- |
| Camera center, marker position, path vertices and image bounds | World units on the chosen plane |
| Viewport width and height | Positive physical pixels |
| `project`, `unproject`, `pick` | Absolute viewport pixels from the top left on the screen side |
| Pinch and rotation anchors | Pixel offsets from the viewport center |
| Marker size and stroke width | Viewport pixels before any host fitting |

[SceneViewport](mir-core/src/commonMain/kotlin/bes/max/mir/SceneViewport.kt) applies a uniform scale and clockwise rotation about the camera center. Use `unproject` once for a map edit. Pass the original pixel to `pick`. For very large tile coordinates see the [split-plane and projection rules](README.md#raster-cartography).

## Camera

A [Camera](mir-core/src/commonMain/kotlin/bes/max/mir/Camera.kt) contains a center, positive pixels per unit and clockwise degrees. `SceneViewport.apply` returns the next viewport. Keep that return value between events. `Set` replaces the pose. `Pan` moves content by screen pixels. `Pinch` takes a positive multiplier. `Rotate` takes a delta in degrees.

The plane is unrestricted by default. To let the center reach every edge, constrain the result of a gesture in world units. The viewport may extend beyond the image even at minimum zoom.

```kotlin
val image = SceneBounds(0.0, 0.0, 1024.0, 768.0)
val moved = view.apply(CameraCommand.Pan(40.0, 12.0))
val bounded = moved.copy(camera = image.centerInside(moved.camera))
```

For resistance during a drag, resolve the pointer delta along each world axis first. Pass the displayed position back on each step. For example, `elasticAxis(4.0, -20.0, 0.0, 1024.0, 32.0)` lets the center travel a short distance past zero. Convert the desired pixel limit to world units at the current scale. On release animate the temporary displacement to zero, retaining only the result of `centerInside` for restoration.

To fit an unrotated image, put the camera at the bounds midpoint and use the smaller of viewport width divided by world width and viewport height divided by world height. At a quarter turn, swap the world extents for that calculation. For a rotated view query, unproject all four viewport corners and bound the results. The enclosing rectangle can include objects outside the visible quadrilateral.

For live follow, let a deliberate gesture stop recentering. Continue updating the cursor while the user inspects the route. An explicit return action can set the camera center to the last reliable fix and preserve scale and rotation. See [live navigation](COOKBOOK.md#live-navigation).

## Raster

For asynchronous sources see [streaming tiles](README.md#streaming-tiles) and the
[two-layer recipe](COOKBOOK.md#stream-a-raster-and-a-styled-vector-layer).
Choose one entry point per surface. Use `MirView` for a Compose-driven clock, `MirRenderer`
for application-managed attachment, or `TileStream` to control every borrow and submission.
The streaming raster painter expects **premultiplied** RGBA8. The scene image API below
uses straight alpha.

Use `ImageLayer` for one decoded image anchored to a world rectangle. Use `RasterLayer` for a collection of decoded `SceneTile` values. Place adjacent tiles on the same grid and use the actual partial extent of an edge tile. An image or raster background can draw underneath selectable geometry without claiming taps.

`SceneImage` copies straight-alpha RGBA8 bytes. The buffer length is width × height × 4. In a Kotlin byte array, `-1` encodes 255. Reuse an image instance for unchanged pixels. Premultiplying the bytes before constructing it can darken translucent edges.

For an offline pyramid, select a source level and coverage, request the needed tiles, decode them and publish the ready set. Keep a revision with each request so late completions cannot replace newer content. A [MirByteSource](mir-core/src/commonMain/kotlin/bes/max/mir/MirByteSource.kt) supplies bytes to a native session. It must cooperate with cancellation, dispatch blocking reads away from the owner and avoid closing its own session inside a read. Connecting that source to a scene tile collection requires a loader in the host. See [visible tile planning](README.md#visible-tile-planning), [tile requests](README.md#tile-requests) and [replacement transitions](README.md#raster-replacement-transitions).

## Layers

Use `replaceComposedLayers(roots, mapOf("routes" to LayerComposition(opacity = 0.5)))` to apply opacity once to overlapping children. Keep group IDs stable. Up to eight groups support normal, multiply and screen blending. A viewport `AlphaMask` rotates clockwise and samples nearest alpha at pixel centers for both rendering and selection. Its integer bounding rectangle is limited to two million pixels. Reuse masks across frames.

Use a single Canvas run for composed scenes. Independently composed markers and callouts are unsupported. A Canvas background composable is outside the blend destination. Include the background as an image layer to blend against it. Native hosts can [compose explicit overlays](GRAPHICS.md#isolated-overlays).

Create a `VectorIcon` from polygons in the unit square. Multiply the desired logical side by display density and round to physical pixels. Call `image(sizePx, colorArgb)` once per size and tint. The latest result is cached by the icon. Reuse that `SceneImage` in markers and rotate the placement. The even-odd fill uses a 4 × 4 sample grid. For the native artwork recorder, advance the artwork revision on tint or density changes.

Call `image.decorate(LayerDecoration(radius, colorArgb, dx, dy), mask)` on flattened artwork. The mask is local to the source. Horizontal and vertical box passes include transparent margins before the result is cropped or tiled. Process the whole artwork before splitting it. Use zero offsets for glow. Keep the returned left and top in placement calculations for asymmetric shadows. Decoration never enlarges the scene hit mask. If the expanded image exceeds the pixel budget the masked source remains. This operation does not blur arbitrary live GPU groups.

Use `cache.stageTransition(current, replacement, progress, overlays)` for aligned, complete map outputs. Use the same alignment token only for the same camera, viewport, coverage and clock. The caller owns coverage and the interaction snapshot. Keep common overlays out of both theme inputs. The prepared frame already contains both sets of staged tiles. The first target replaces the background with the current output scaled by the complementary byte weight. The second adds the new weighted output. Reverse progress on the same pair to interrupt. If submission fails keep the accepted hit state and restage the original complete theme. Do not retain staged frames across context loss.

Submit the complete root list in paint order with `replaceLayers`. A group occupies one position in its parent. Within it, children retain their order. A hidden ancestor hides its subtree. Opacity multiplies through the group, layer and object. Three factors of 0.5 give an effective opacity of 0.125.

| Node | Payload | Typical use |
| --- | --- | --- |
| `LayerGroup` | Ordered child nodes | Toggle all annotations together |
| `RasterLayer` | Tiles with world bounds | Offline base map |
| `ImageLayer` | One image and its bounds | Floor plan or photograph |
| `PolygonLayer` | Closed paths | Filled areas |
| `PathLayer` | Paths | Routes and recorded segments |
| `MarkerLayer` | Markers | Places, photos and live positions |

Use stable, nonblank layer IDs throughout the tree and globally unique object IDs. Reserve `@mir:group:` for generated clusters. Reordering changes who paints last and wins an overlapping hit. Removal means omitting a node from the next root list. Clear a removed selection and release its timeline track. Keep separate paths across recording gaps. Use explicit closed paths for polygons.

For infrequent changes, construct new lists and submit them together. For incremental marker edits, keep a `MarkerLayerState` per layer and put related changes in one transaction. Observe `revisions` and read the committed state once per update. `snapshot()` returns a `SceneLayer` for the existing `replace` entry point. The typed tree uses `MarkerLayer`. Choose a single owner and one submission path per update. See [batched edits](COOKBOOK.md#batched-marker-edits).

## Styled paths

Use [StyledPath](mir-core/src/commonMain/kotlin/bes/max/mir/StyledPath.kt) to sample a line before rendering. Keep the same object ID when changing its style. This API currently samples source edges independently of the camera. The existing `ScenePath` and `PathLayer` still render uniform colors.

`PathGeometry` copies the ordered points. Pass the first vertex index of each later run as a break. For five points with a break at vertex 3, the three edges are 0–1, 1–2 and 3–4. Coincident points keep their indices. Every run needs at least two vertices.

For a long continuous run, use `PathGeometry.packed` with interleaved coordinates and build [PathDetail](mir-core/src/commonMain/kotlin/bes/max/mir/PathDetail.kt) on a worker with native bindings. It indexes nested intervals once, retaining a deviation bound and any mandatory splits for the supplied vertex channel. Query a padded world rectangle with the pixel tolerance divided by the largest projection scale. A zero tolerance disables reduction. An over-budget query returns null so the caller can retry with a different tolerance. The returned pairs refer to the original vertices. Preserve each pair independently through clipping. See the [example](COOKBOOK.md#sample-a-styled-path).

Attach any number of uniquely named channels. `PathValues.vertices` linearly interpolates the numeric value before applying the palette. `PathValues.segments` holds a value constant on each edge. For both, NaN marks a missing measurement. Either missing endpoint selects the missing color for the entire edge. Only a geometry break interrupts the line. The caller owns units, time alignment, gap policy and the choice of palette.

`ColorRamp` clamps to its ends and blends premultiplied components in encoded sRGB. Supply and receive straight ARGB8. Use [the executable example](COOKBOOK.md#sample-a-styled-path) to switch paint without copying coordinates or measurements.

For camera-dependent geometry, prepare [ScreenStroke](mir-core/src/commonMain/kotlin/bes/max/mir/graphics/ScreenStroke.kt) per continuous run on a worker. Share one style instance to share the coverage atlas. Use opaque colors, widths of 1–12 physical pixels and a solid paint or a vertex gradient with samples in the ramp domain. A 253-sample ramp approximates the palette. Missing edges use a separate color. Each visible piece consumes three textured quads with round ends. Reproject on camera or surface changes and retain the result for dash animation. Dash distances use original arc length at horizontal scale. A nonuniform projection stretches them with direction. Round caps shorten visible gaps. Handle a null projection or draw list by retrying or using a simpler representation.

Call [rasterize](mir-core/src/commonMain/kotlin/bes/max/mir/PathRaster.kt) with a `SceneViewport` to produce a premultiplied RGBA8 texture through native code. This synchronous reference allocates a viewport-sized image and rebuilds track blocks. Run off the UI thread, retain unchanged textures and handle a null result. The default 16 MiB output limit is separate from coverage scratch space. Pass a smaller `maxBytes` for constrained uploads. Android and JVM use JNI. The iOS implementation uses the same [C entry point](native/include/mir/geometry/track.h) through Kotlin/Native.

## Gestures

Convert pointer coordinates into viewport pixels first. When a host centers and uniformly fits a viewport, subtract its letterbox offset and divide by the fit scale. Convert dp to pixels at the UI boundary.

For optional release motion, create one experimental `FlingTrajectory` from the magnitude of the release velocity divided by screen density. For example, `FlingTrajectory(800.0).distanceAt(0.75)` returns 120 dp. Subtract the previous sample and multiply by the release direction and density to pan in pixels. Stop on a new touch or camera command. The [trajectory tests](mir-core/src/commonTest/kotlin/bes/max/mir/FlingTrajectoryTest.kt) exercise multiple frame rates.

For a simultaneous pinch, turn and drag, use the same pointers to compute both centroids. Anchor the scale and turn at the previous centroid and finish with the centroid displacement. The [gesture replay](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/GestureCookbookTest.kt) starts with a rotated camera.

```kotlin
val x = before.x - view.width * 0.5
val y = before.y - view.height * 0.5
return view.apply(CameraCommand.Pinch(x, y, zoom))
    .apply(CameraCommand.Rotate(x, y, turn))
    .apply(CameraCommand.Pan(after.x - before.x, after.y - before.y))
```

A new touch should interrupt any host-driven flight or fling. Keep one gesture owner for a touch sequence. For native motion see [camera motion](README.md#raster-pipeline).

## Markers

A marker has a world point, an image and a screen size. The longer image side sets the size in pixels. The center stays fixed as the image scales or rotates. Rotation is screen-relative. For a map-relative direction, combine its heading with the camera turn once. A screen-upright label can retain zero rotation.

Pick against the displayed frame. A transparent image texel lets a lower object receive the hit. A photo can supply the same marker image field as an icon. Keep photo membership and page selection in the application and swap the visible artwork when the page changes. For a stack, see the [photo stack sample](mir-sample/src/commonMain/kotlin/bes/max/mir/sample/PhotoStack.kt) and [image residency](README.md#marker-image-residency).

## Clustering

For a small scene, set a common `clusterGroup` on nearby markers in the same layer. The scene uses world-aligned cells with a screen-sized interval. Two neighbors can straddle a cell boundary. The first marker supplies group artwork. Read `MarkerItem.members` for the real IDs. Keep a moving cursor independent with a null group. Passing a real `selectedId` to `frame` separates that item from the group.

Use [ClusterLodPolicy](mir-core/src/commonMain/kotlin/bes/max/mir/ClusterLodPolicy.kt) to switch between dot, icon and detail images. The scene uses log base two of pixels per unit. Tune thresholds to your world units. Hysteresis reduces flicker near a boundary. A manual detail override wins over automatic selection.

For a large catalog, query [MirClusterIndex](mir-core/src/commonMain/kotlin/bes/max/mir/MirClusterIndex.kt) on a native-enabled target. Resolve members before replacing the catalog or making another query. Keep a mapping between native numeric IDs and scene IDs. Run expensive work away from the UI, close the index at teardown and project only the chosen results. [Expansion](mir-core/src/commonMain/kotlin/bes/max/mir/ClusterExpansion.kt) can zoom, fan out markers or show a list. Preserve original coordinates when spreading display positions. See [planar clustering](README.md#planar-clustering).

## Animation

Use one [SceneTimeline](mir-core/src/commonMain/kotlin/bes/max/mir/SceneTimeline.kt) and one monotonic nanosecond clock. Animate a stable object ID, build a fresh base frame and sample it once for presentation and picking. At the deadline present the final sample before allowing the frame loop to sleep.

- Marker translation is relative to the base point in world units. Rotation takes the shortest turn. Scale and opacity multiply base values. A pulse grows and returns, while a spring can overshoot the scale target.
- Reveal follows the projected path length. Initialize reveal to zero with a zero-duration command before animating it to one. A partially revealed polygon is an open stroke.
- For a crossfade put the destination image in the base marker and pass the previous image to `animate`. See [interruption and image limits](README.md#scene-motion).
- Retarget at the current clock time to continue from the displayed pose. `cancel` freezes it. `remove` clears the track and exposes the base pose. To keep the endpoint after removal, commit the endpoint to the base scene first.
- Set `reducedMotion = true` to apply the destination immediately. Schedule another tick only while `running(now)` returns true or other work is pending.

## Compose

The [default profile](README.md#connecting-mir) includes Compose. See the [Compose recipes](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/cookbook/ComposeCookbookTest.kt).

Use `MirMap` when the screen owns the viewport, ordered layers and selection. Pass the selected ID back after a pick and clear it on an empty tap. Hoist state that must survive screen recreation. Keep image instances and layers stable across unrelated recompositions.

Use [MirSceneCanvas](mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirSceneCanvas.kt) when the screen already has a frame, including a sample from the timeline. Scope custom content by `MarkerItem.layerId` and object ID. Leave other objects in their original draw order. The canvas applies marker size, rotation and opacity. Align the custom visual with the bitmap hit mask. Give a badge or callout a single interaction owner, and retain the same object ID when handing selection between presenters. See [interaction handoff](README.md#interaction-handoff).

In this Compose host, `MarkerMode.Native` selects batched Canvas artwork. It does not open a Vulkan or Metal surface. Bmaps owns its mobile surface adapter and platform-specific marker admission. A state revision currently copies the layer into an immutable presentation list. Apply transactions to bounded visible sets when frequent changes make that cost significant.

### Overlays on a native surface

Use [MirSurfaceMap](mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirSurfaceMap.kt) when a platform renderer already owns the base pixels. The surface fills the viewport. Supply only visible Compose markers with stable IDs. Compute top-left offsets in physical pixels from the same camera snapshot as the surface, using the measured child size. Higher z values appear in front. The host can attach one gesture handler through `overlayModifier` and consult the size map during input. Keep GPU-only items out of this overlay to avoid drawing or picking them twice. See `SurfaceLabels` in the [Compose cookbook](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/cookbook/ComposeCookbookTest.kt).

For a custom graphics adapter, allocate one `TextureSlotCache` per surface and reuse its `QuadVertexBuffer`. Stage the frame, upload missing images and pack the staged geometry inside the synchronous submission callback. Reset the cache when the texture context is lost. The [frame example](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/GraphicsFrameExampleTest.kt) shares one texture between two placements. It demonstrates the submission contract without opening a native window.

## Performance

1. Measure the same camera trace, dataset and visible object count before and after a change. Record how many objects reached the frame and how many were omitted.
2. Bound the candidate set before calling `frame`. The scene projects submitted objects. A small marker transaction can still lead to expensive full-scene projection.
3. Reuse decoded images and measure resident bytes separately from upload bytes. Budget both images during a crossfade. Avoid copying RGBA buffers on every tick.
4. Track dropped frames, frame intervals, CPU and GPU memory, and idle submissions. Compare picks and pixels at the same camera revision. A host test cannot measure surface presentation.

Use the [replay and capture formats](README.md#renderer-replay-and-frame-capture), [frozen budgets](README.md#m05-frozen-budgets) and [dense replay](GRAPHICS.md#native-dense-replay) for reproducible measurements.

## Troubleshooting

| Symptom | First check |
| --- | --- |
| Marker drifts under a pinch | Subtract half the viewport from the absolute anchor. Verify the [gesture invariant](COOKBOOK.md#gesture-replay). |
| Taps miss after rotation | Pick in viewport pixels from the frame actually shown. Undo host fitting only once. |
| A route covers its pin | Move the marker layer after the path and check ancestor visibility. |
| A cursor disappears into a group | Leave its group null. Check whether a second clustering pass includes it. |
| Image colors look dark around edges | Check RGBA order and supply straight alpha to `SceneImage`. |
| Animation jumps backward | Check the clock origin, track removal and whether the endpoint was committed. |
| The UI keeps requesting frames | Sample the endpoint and inspect pending work after `running` becomes false. |
| The view stays blank after reattachment | Check positive surface dimensions, session owner, current generation and [recovery](GRAPHICS.md#recovery). |
| JVM cannot load the cluster library | Use a JNI-enabled test host or run the pure scene recipes without the index. |
| Gradle cannot find `:mir-compose` | Check the project root and [conditional module settings](settings.gradle.kts). |

## Standalone samples

| Goal | Start here |
| --- | --- |
| Run deterministic scenes without an app | [Cookbook](COOKBOOK.md) |
| Use published artifacts from a separate build | [JVM smoke consumer](verification/publication-consumer/src/jvmMain/kotlin/smoke/JvmSmoke.kt) and [publication checks](README.md#local-publication) |
| Attach and drive a surface | [Interactive session](mir-sample/src/commonMain/kotlin/bes/max/mir/sample/InteractiveSession.kt), [Android](MOBILE.md#interactive-android-sample) and [iOS](MOBILE.md#interactive-ios-sample) |
| Explore custom artwork and selection | [Marker Lab](GRAPHICS.md#marker-lab) and [handoff host](mir-sample/src/commonMain/kotlin/bes/max/mir/sample/MarkerHandoffHost.kt) |
| Check the native core without a GPU | [Headless tests](README.md#headless-native-tests) and [C ABI](README.md#c-abi) |

## API stability

Pin the published release. For engineering snapshots also record the source revision because the same snapshot coordinate can refer to different builds.

| Surface | Compatibility policy |
| --- | --- |
| Versioned C boundary | Use the [C ABI version](README.md#c-abi) and the public include paths. Check the version before creating a session. Keep matching headers and binaries together. |
| Published Kotlin libraries | Use public declarations from the chosen release and matching KDoc. Recompile consumer tests when upgrading snapshots. Follow the [compatibility policy](DISTRIBUTION.md#compatibility) for release upgrades. |
| Scene and integration behavior | Check the compatibility baseline for ordered layers and the experimental status of streaming, composition and backend APIs. Keep adapter code in one place and replay selection, ordering and camera tests on upgrade. |
| Renderer internals, sample hosts and verification tools | Treat these as implementation examples. Avoid depending on private headers, generated shader names, JNI entry points or fixture internals from application code. |

Run `gradle -Pmir.checkAbi=true checkKotlinAbi` from the default mobile build on macOS. Kotlin compares the core and Compose JVM and iOS declarations with the checked-in dumps. After a [local mobile publication](README.md#local-publication), run `python3 verification/android_abi.py /absolute/path/to/repository` with JDK 21. It compares the Android session factory and bgfx JNI method descriptors in the AAR. The checks cover signatures. They cannot establish source compatibility of all call sites, default values or rendering behavior.

Only after reviewing intended API changes, regenerate the affected references with `updateKotlinAbi` under the same flag or `android_abi.py --update` with the repository path. Review the diff before committing it.

Before adopting a new revision, compare the public declarations and defaults, run the cookbook and verify the [independent consumer](README.md#local-publication) for each target you ship. The portable and mobile publication checks cover different dependency and linkage paths.

## Native capabilities

Call `mirNativeAvailable()` before constructing a `MirClusterIndex`, building `PathDetail` or using `TilePreparationRamp`. A JVM application without the native library can still build a `MirScene`, project a camera and pick objects. Use the [quick start](#quick-start) on that path. Native availability does not guarantee a mobile surface or GPU lease.

```kotlin
fun openPlan(owner: CoroutineScope, limits: TileLimits): MirResult<MirRenderer> =
    if (mirNativeAvailable()) openMirRenderer(owner, limits)
    else MirResult.Err(MirError.DriverFailure)
```

The stream factories also check availability directly. A missing or incompatible JNI protocol returns `DriverFailure` before allocating native work. Nullable vector and path operations report failure through their normal return values. JNI availability is fixed on first use in a class loader. Keep the matching Android native dependency selected by Gradle.

## Mobile tile surface

Android 10 (API 29) uses a TextureView to preserve adjacent Compose content. Enable hardware acceleration for the host window and budget for the extra composition pass. Android 11 and later use SurfaceView. On both paths, hiding the window or an ancestor Android view stops the renderer even if Android retains the surface. Showing it starts a fresh stream. Hide the old host before showing its replacement. Opacity alone does not release the renderer.

`MirTileSurface` derives a physical viewport from its native window. It opens a new stream after attachment. Keep your reader and source stable across camera updates. The host caps cold uploads at 8 MiB and retains smaller application limits. The manual presenter API keeps its own budget. A replacement reader must remain usable until earlier work drains. Change the paint revision for different visual rules. Equivalent built-in vector declarations can reuse the same revision.

```kotlin
@Composable
fun Drawing(camera: Camera, scan: MirTileSource, report: (MirError) -> Unit) {
    MirTileSurface(camera, Modifier.fillMaxSize(), onFailure = report) {
        tileLayer("scan", scan)
    }
}
```

Use the `onFailure` overloads of `MirView` and geographic `MirMap` to distinguish invalid content, closure and driver loss. Their older overloads stop presenting the failed generation without reporting the reason. The surface reports a failed native stop synchronously before draining readers, even during coroutine cancellation. After a fatal graphics error Android can skip Vulkan and try GLES. Fatal GLES and Metal evidence prevents another unsafe start for the same application build. A new Android installation timestamp or Apple bundle build number starts with fresh evidence.

Only one raster window can own bgfx at once. The host retries a busy lease for about two seconds. It stops native work on window destruction. On effect cancellation it stops the device before closing the stream and joining readers. Each new window gets one attempt to finish a previously failed stop. Failure reports a driver error and keeps the owner reserved. A failure callback is not a reader disposal signal. A new window gets an empty texture cache. Use a changed Compose key to retry persistent errors. An accepted viewport is a submission record. Display timing requires platform instrumentation. Keep a custom presenter if you need per-address retry or independent submission control. Owner cancellation closes the frame channel after child work returns. Always close the renderer on its owner thread.
