# Mir cookbook

These examples use generated pixels, deterministic coordinates and explicit timestamps. They run without Bmaps or a network source. Start with the [developer guide](GUIDE.md#quick-start) for setup.

From the Mir directory, run the common tests on JVM.

```sh
gradle -Pmir.mobile=false :mir-core:jvmTest --tests 'bes.max.mir.cookbook.*'
gradle -Pmir.mobile=false :mir-compose:jvmTest --tests 'bes.max.mir.compose.cookbook.*'
```

The [scene recipes](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt) share a 400 × 200 viewport centered at world (0, 0), with two pixels per world unit. The [gesture replay](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/GestureCookbookTest.kt) and [Compose recipes](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/cookbook/ComposeCookbookTest.kt) each declare their own viewport. Copy a complete file to keep the fixtures, imports and assertions together.

## Offline map

Run `offlineMap` in [SceneCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). Two adjacent tiles cover the viewport. A park, a trail and a gate overlap. Put the base first and the overlays in a group.

```kotlin
val overlays = LayerGroup("overlays", listOf(areas, paths, pins), opacity = 0.5)
val scene = MirScene()
scene.replaceLayers(listOf(base, overlays))
val shown = scene.frame(viewport)
```

| Action | Expected result |
| --- | --- |
| Tap the shared center | The gate wins. Group, layer and marker opacity combine to 0.125. |
| Tap (200, 140) | The park wins away from the trail. |
| Move the trail after the markers and project again | The trail wins at the center. The previous frame still picks the gate. |
| Hide the overlays | Neither tile consumes the tap. |

For a real package, replace the two one-pixel images with decoded tiles. Derive their bounds from the source grid. Retain the same grid for markers and paths. Keep map loading and cancellation in the [raster owner](GUIDE.md#raster).

## Live navigation

Run `liveNavigator` in [SceneCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). A stop and a bench share a group. The live cursor has its own ID and a null cluster group. It stays pickable even when its footprint overlaps a group.

```kotlin
val free = viewport.apply(CameraCommand.Pan(30.0, 0.0))
val next = cursor.copy(point = ScenePoint(24.0, 5.0), rotation = 30.0)
update(next)
val inspecting = scene.frame(free, selectedId = "stop")
```

While inspecting, a new fix changes the cursor without moving the camera. The selected stop remains separate and uses full automatic detail. Returning to follow replaces only the camera center. The test checks that the cursor is now at (200, 100). A production caller should reject stale fixes before moving the camera and keep the last inspection view during a gap.

For a large catalog, separate the fast-moving cursor from the less frequently changing places. See [clustering](GUIDE.md#clustering) and [transactional edits](#batched-marker-edits).

## Image inspection

Run `inspectImage` in [SceneCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). The image has two columns and one row. Its world bounds run from (0, 0) to (2, 1). The point (1.5, 0.5) is the center of the right-hand texel.

1. Project the inspection pin and record its screen position.
2. Zoom by 1.5 and turn clockwise by 90 degrees about that position.
3. Check that the image has local dimensions 300 × 150 pixels and a 90-degree rotation. A rotated bounding rectangle has different dimensions.
4. Pick the original pixel. The scratch remains selected. A tap on an uncovered part of the image returns null.

For a full-resolution photograph, use its intrinsic width and height as the world extents. Store inspection coordinates in that space so edits survive a resize. Use [the same viewport transform](GUIDE.md#coordinates) for an unprojected new annotation.

## Gesture replay

Run `pinchTurnAndDrag` in [GestureCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/GestureCookbookTest.kt). The test starts at 35 degrees and combines a 1.25× pinch, a 40-degree turn and a drag. Check the result using the point the user actually held.

```kotlin
val held = view.unproject(before)
val next = transform(view, before, after, zoom = 1.25, turn = 40.0)
val screen = next.project(held)
assertEquals(after.x, screen.x, 1e-8)
assertEquals(after.y, screen.y, 1e-8)
```

The expected result is (390, 245). If only a centered pinch succeeds, check the [anchor conversion](GUIDE.md#gestures).

## Batched marker edits

Run `markerBatch` in [SceneCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). Keep one owner for the layer. Publish related edits together and read the revision after the transaction.

```kotlin
val state = MarkerLayerState("places")
val before = state.revisions.value
state.transaction {
    add(SceneMarker("gate", ScenePoint(0.0, 0.0), blue, 24.0))
    add(SceneMarker("bench", ScenePoint(32.0, 0.0), green, 16.0))
}
assertTrue(state.revisions.value > before)
val snapshot = state.snapshot()
```

To interoperate with a flat scene, submit the committed snapshot through `scene.replace(listOf(snapshot))`. In an ordered tree, build a `MarkerLayer` from the state ID, marker list, visibility and opacity. Preserve selection by object ID. Avoid recreating mutable state for each frame.

## Sample a styled path

[StyledPathRasterTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/StyledPathRasterTest.kt) renders both gradient modes and a rotated solid stroke. It compares native pixels with `colorAt` on JVM with JNI and iOS Simulator.

Run [StyledPathExampleTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/StyledPathExampleTest.kt) for a solid line and a numeric gradient. The following sample returns opaque purple at the midpoint.

```kotlin
val geometry = PathGeometry(listOf(ScenePoint(0.0, 0.0), ScenePoint(10.0, 5.0)))
val blue = 0xff0000ff.toInt()
val red = 0xffff0000.toInt()
val style = StrokeStyle(6.0, StrokePaint.Solid(blue))
val data = listOf(PathValues.vertices("level", doubleArrayOf(0.0, 10.0)))
val measured = StyledPath("route", geometry, style, data)
val paint = StrokePaint.Gradient("level", ColorRamp(0.0 to blue, 10.0 to red), 0)
val gradient = measured.withStyle(style.copy(paint = paint))
check(gradient.colorAt(0, .5) == 0xff800080.toInt())
```

[ScreenStrokeTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/ScreenStrokeTest.kt) exercises clipping, rotation, shared textures and phase updates. With native bindings and the variables above, build the stroke on a worker and keep the projection while the camera stays still.

```kotlin
val opaque = StrokePaint.Gradient("level", ColorRamp(0.0 to blue, 10.0 to red), blue)
val stroke = bes.max.mir.graphics.ScreenStroke(measured.withStyle(style.copy(paint = opaque)))
val view = SceneViewport(Camera(5.0, 2.5, 10.0, 0.0), 200, 150)
val projection = checkNotNull(stroke.project(view))
val frame = checkNotNull(projection.draws(100, offsetPx = 4.0))
```

For a native-backed zoom query, use a conservative bound of 100 pixels per unit and a half-pixel tolerance. [PathDetailTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/PathDetailTest.kt) also checks missing values, peaks and clipping candidates.

```kotlin
val line = PathGeometry.packed(doubleArrayOf(0.0, 0.0, 1.0, .001, 2.0, 0.0))
val detail = PathDetail(line)
val pairs = detail.edges(ScenePoint(-1.0, -1.0), ScenePoint(3.0, 1.0), .5 / 100, 8)
check(pairs.contentEquals(intArrayOf(0, 2)))
```

## Compose map graphics

The [executable examples](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/OverlayCompositionTest.kt) show two independent entry points.

- Use `arrowFrame()` with `MirSceneCanvas` for a masked vector marker. The returned scene frame owns picking. A tap on the glow leaves the marker unselected.
- Use `fade(cursor)` for a shared overlay above two aligned themes. Submit the staged result through the [native bridge](GRAPHICS.md#isolated-overlays). Keep one slot cache per graphics context.

For a native overlay, start with the unstaged frame and use half-open indices after vector insertion.

```kotlin
val style = LayerComposition(opacity = .8, mask = mask, blend = LayerBlend.Screen)
val overlay = OverlayGroup(frame.rasterEnd, frame.draws.size, style)
val source = frame.composeOverlays(listOf(overlay))
val staged = source.stage(cache)
```

Check `cache.fits(staged.frame)` before upload. Retry from `source` after rejection. A rejected required mask must never expose unmasked content.

### Density tiles

Project samples to tile pixels on a worker. Include neighbors up to one radius outside each edge and use the same peak on all tiles. The kernel adds weights before applying the palette. The output is a reusable premultiplied texture.

```kotlin
val colors = ColorRamp(0.0 to 0x00116fff, 1.0 to 0xffff3311.toInt())
val density = Heatmap(radiusPx = 40.0, peak = 2.0, ramp = colors)
val image = density.render(256, 256, listOf(HeatPoint(42.0, 100.0), HeatPoint(65.0, 90.0)))
```

[Density tests](mir-core/src/commonTest/kotlin/bes/max/mir/HeatmapCompositionTest.kt) cover pixel centers, cropping and rejected workloads. A call supports up to 2,097,152 pixels, one million input samples and 32 million candidate visits. Split oversized regions spatially before rendering.

### Compare aligned maps

Pass two complete outputs with the same alignment token, viewport and clock. Both contain all map-anchored graphics. Fixed controls belong in the final overlay list.

```kotlin
val lens = MapComparison.Lens(ScenePoint(160.0, 120.0), radius = 72.0, zoom = 2.0)
val staged = cache.stageComparison(primary, secondary, lens, overlays = listOf(cursor))
```

Submit directly. Use pane dimensions in paired mode. A divider uses `MapComparison.Divider(160.0)`. Test HUD controls first, then call `hitHandle` on pointer down. Capture only that gesture and preserve the grab offset when moving the handle with `drag`. Use the last accepted control's `secondary(pixel)` to select the map and `source(pixel)` to undo magnification before picking. The lens magnifies existing pixels at the same map detail.

Empty group records mean only the primary output was staged. Disable comparison input in that case. If the native allocation fails, submit the primary alone to retire unused targets before retrying. Paired mode requires two targets per pane within the same 64 MiB ceiling. See [comparison tests](mir-core/src/commonTest/kotlin/bes/max/mir/ComparisonCompositionTest.kt).

### Light a height tile

Supply a north-up height grid with one additional sample on every side. For a 256 × 256 interior, provide 258 × 258 samples. Read the halo from the same grid as adjacent tiles. Convert missing sentinels to NaN and supply physical east and south spacing in the height unit. Prepare normals once on a worker.

```kotlin
val tile = ReliefTile(256, 256, samples, spacingX = 30.0, spacingY = 30.0)
val light = ReliefLight(azimuth = 315.0, altitude = 45.0)
val source = frame.withRelief(listOf(tile.quad(corners)), light)
val staged = source.stage(cache)
```

Update the light while retaining the tile. The fragment shader decodes the normal and computes directional diffuse light plus ambient fill. A missing center or cardinal neighbor leaves the pixel transparent. For a CPU fallback, replace the normal texture with `tile.shade(light)` in a regular quad. This reference matches lighting at texel centers. Sampling filtered normals before lighting can differ from filtering shaded pixels. See [slope and missing-data tests](mir-core/src/commonTest/kotlin/bes/max/mir/ReliefCompositionTest.kt).

## Animated route and cursor

Run `animateRouteAndCursor` in [SceneCookbookTest](mir-core/src/commonTest/kotlin/bes/max/mir/cookbook/SceneCookbookTest.kt). A 40-unit path and its cursor share a 400 ms clock. The base path is complete, so first initialize its reveal channel.

```kotlin
val clock = SceneTimeline()
val end = 400_000_000L
clock.animate("route", ScenePose(reveal = 0.0), now = 0L, duration = 0L)
clock.animate("route", ScenePose(), now = 0L, duration = end)
clock.animate("gps", ScenePose(x = 40.0, rotation = 90.0), now = 0L, duration = end,
    pulse = 0.25, previousImage = green)
val halfway = clock.sample(scene.frame(viewport), end / 2)
```

At 200 ms, the visible line ends at the cursor center (240, 100). The marker is 20 pixels wide and halfway through a green-to-blue crossfade. The example freezes the cursor and lets the path finish. Removing the tracks restores the original pose. See [SceneTimelineTest](mir-core/src/commonTest/kotlin/bes/max/mir/SceneTimelineTest.kt) for interruption and reduced motion.

## Compose selection

Open [ComposeCookbookTest](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/cookbook/ComposeCookbookTest.kt). Copy `StopsMap` and its fixtures into a Compose host to render the declarative version. Passing the picked ID back into the map makes selection explicit.

```kotlin
val layers = remember { stopsAndCursor() }
var selected by remember { mutableStateOf<String?>(null) }
MirMap(viewport = mapView, layers = layers, modifier = modifier,
    selectedId = selected, onPick = { selected = it })
```

For custom content, use `HighlightedStop` from the same file. The predicate checks both the layer ID and the selected object ID. Only a selected stop receives custom artwork. The navigation cursor keeps its bitmap even if picked. The square highlight matches the opaque square hit mask.

The common test checks scoping and frame picks. The composables are compile examples. To check touch behavior in a running host, tap the stop, tap the cursor, then tap empty space. The highlight should appear only for the first tap.

## Where to go next

- For native rendering and handoff, open the [standalone samples](GUIDE.md#standalone-samples).
- Before shipping a consumer, review [API stability](GUIDE.md#api-stability) and [publication checks](README.md#local-publication).
- For unexpected results, compare the [troubleshooting checks](GUIDE.md#troubleshooting) with the assertions above.

## Stream a raster and a styled vector layer

Run [TileStreamConsumerTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamConsumerTest.kt)
with the [host JNI build](MOBILE.md) and `--tests '*TileStream*'`. It uses generated RGBA8 and
a synthetic MVT layer named paths. Keep a single renderer on a confined dispatcher.

```kotlin
renderer.layers {
    tileLayer("scan", raster)
    tileLayer("overlay", vector, opacity = .5f)
}
renderer.update(viewport, generation)
while (renderer.awaitFrame() == generation) {
    renderer.draw(nextDisplayTimeNanos(), present)
}
```

The host supplies the display clock and synchronous presenter. Handle errors and cancel the
loop before suspending the surface. Request another tick if staging can advance. In Compose,
mount the following beside the native surface instead of running the loop yourself.

```kotlin
MirView(renderer, viewport, generation, present) {
    tileLayer("scan", raster)
    tileLayer("overlay", vector, opacity = .5f)
}
```

The limits overload owns its renderer. The renderer overload only suspends the generation
on disposal. The streaming MirMap overload uses normalized XYZ coordinates. For a level z,
use 2^z columns and set units per pixel to 1 / (tile width × 2^z).
Neither wrapper creates a window or retains borrowed frames.

### Verify density selection and overview delivery

[TileStreamSelectionTest](mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/TileStreamSelectionTest.kt)
combines 256 and 512 px matrices with unrelated level IDs, probes the hysteresis band,
and checks a shared boundary beyond 2^55. The overview case follows the offline viewer's
1056 × 1088 fit, 10× zoom and return. It uses synthetic opaque pixels. It checks projected
area and texture ceilings, without measuring end-to-end rendering or display quality.

From the checkout parent of the Mir build with JDK 21, CMake and Ninja on PATH:

```sh
cmake -S mir -B mir/build/jni -G Ninja -DMIR_HOST_JNI=ON -DBUILD_TESTING=OFF
cmake --build mir/build/jni --target mir_core
./gradlew -p mir --offline --console=plain --max-workers=4 -Pmir.jniHostDir="$PWD/mir/build/jni" :mir-core:jvmTest --tests '*TileStream*' :mir-compose:jvmTest --tests '*TileStream*'
./gradlew -p mir --offline --console=plain --max-workers=4 -Pmir.mobile=true :mir-core:iosSimulatorArm64Test --tests '*TileStream*' :mir-compose:iosSimulatorArm64Test --tests '*TileStream*' :mir-compose:compileAndroidMain --continue
```

## Perspective surfaces

For a raster frame in physical pixels, call `PerspectiveView(frame.width, frame.height, 42).compose(frame).stage(cache)` before submission. Keep the view with the successfully submitted frame until replacement or surface retirement. Convert both gesture centroids with `view.ground(point)` before a flat pan or pinch. A null result means the ray missed the depth interval. Project screen-sized symbol anchors with `view.project(point)` and draw the artwork in a separate screen overlay.

For a plane with screen-space overlays, stage the tiles first. Pass the first screen draw index after staging and submit the result directly. Here the last two draws are upright pins.

```kotlin
val staged = cache.stageTiles(frame)
val view = PerspectiveView(staged.width, staged.height, 42)
val scene = view.compose(staged).withSurfaceBackground(
    argb = 0xff101318.toInt(), screenStart = staged.draws.size - 2,
)
```

Reuse a height grid between poses. Recompute its rectangle and the conversion from source height units for each camera. For a 600 by 400 viewport with an already staged raster frame, a minimal hill looks like this.

```kotlin
val grid = TerrainGrid(3, 3, floatArrayOf(0f,0f,0f, 0f,80f,0f, 0f,Float.NaN,0f))
val view = PerspectiveView(600, 400, 44)
val surface = grid.drape(frame, view, ScenePoint(0.0, 0.0), ScenePoint(600.0, 400.0), 1.0)
```

For dynamic lighting, prepare a [relief tile](#light-a-height-tile) with the same sample dimensions as the grid and a one-sample halo. Reuse its normals as the sun moves. Pass `light = relief.shade(ReliefLight(315.0, 40.0))` as the final argument to `grid.drape`. Brightness modulates existing textured vertices without adding a texture slot or changing the depth mesh.

Submit `surface.composition` directly when available. Resolve terrain taps with `surface.pick(pixel)` on the submitted surface. Keep draws in paint order. Rectangles must be axis-aligned. Each shared tile edge splits every overlapping grid, including coarse fallback coverage. A missing sample uses zero. Preparation declines frames above 512 rectangles or 49,152 transient vertices. The host can fall back to ordinary raster rendering.

For terrain panning, use `surface.anchors(previous, current)` on each submitted frame. Both locations use the elevation under the previous centroid. A missed ray allows the host to fall back to the plane for both locations together.

For a small building on a flat patch, submit the result of the following call when it fits.

```kotlin
val city = surface?.decorate {
    val block = listOf(ScenePoint(10.0, 20.0), ScenePoint(45.0, 20.0),
        ScenePoint(45.0, 60.0), ScenePoint(10.0, 60.0))
    extrude(block, 0.0, 32.0, 0xffede9da.toInt(), shadow = true)
}
```

For screen-aligned labels, project anchors with the same view and sampled heights used for this frame. Call `surface.composition.withScreenOverlays(listOf(labelQuad), 0xff202020.toInt())` on a staged surface, or call it on the decorated result. The second pass preserves glyph size and ignores depth. Filter occluded anchors before submission when needed.

`extrude` requires a strictly convex footprint. For concave roofs or courtyards, triangulate the cap with its holes and add only perimeter walls. For example, `surface?.decorate { triangle(ScenePoint(10.0, 10.0), 0.0, ScenePoint(30.0, 10.0), 0.0, ScenePoint(10.0, 10.0), 25.0, 0xffc7b9aa.toInt()) }` draws half a vertical wall.

Mir shades walls using a fixed directional light and shares the primary depth buffer with the terrain. The optional projected roof shadow assumes a horizontal receiver at the base. It uses a small elevation bias and leaves receiver depth intact. It can cut through a slope, so the Lab city leaves it disabled. Terrain picking ignores solids.

Use one distance profile for drawing and playback. In this example the input uses the frame's pre-tilt pixel coordinates.

```kotlin
val path = FlightPath(listOf(
    FlightPoint(ScenePoint(20.0, 60.0), 12.0),
    FlightPoint(ScenePoint(100.0, 140.0)),
    FlightPoint(ScenePoint(240.0, 90.0), 72.0),
))
val ribbon = surface?.decorate { track(path, 6.0, 0xffffb41f.toInt()) }
val target = path.camera(.5)
```

For a moving camera keep the original profile in world units. Use `camera(progress)` to sample a smoothed target in that space and convert the profile to the current frame for drawing. Use `sample(progress)` for the exact position along the polyline. The caller owns elapsed time, zoom, interruption and conversion of elevations. Each round join or cap costs 12 triangles and each segment costs two. Geometry shares the terrain vertex budget.

Use `surface.composition.withSurfaceBackground(0xff101318.toInt())` to clear the entire viewport before drawing. The same call works on a tilted plane or decorated terrain. Omit the solid background quad from the source mesh so it cannot receive terrain hits.

## Project overlays and pick geometry

Use a single transform for a rectangular world window and both interaction directions. The elevation passed to projection is in pixels. Ground inversion intersects the zero-height plane. Use the terrain mesh for an elevated hit.

```kotlin
val transform = OverlayProjection(900, 600, -2.0, 0.0, 8.0, 3.0, 39.0, PerspectiveView(900, 600, 55))
val screen = checkNotNull(transform.project(3.2, 1.1))
val world = checkNotNull(transform.ground(screen.x, screen.y))
val hit = frame.draws.lastOrNull { it.hitGeometry(screen.x, screen.y, margin = 2.0) }
```

Use `PlacedPoi.contains` for alpha-aware icon hits. See the [round-trip and edge tests](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/OverlayProjectionTest.kt).

## Place point and road labels

Use `bes.max.mir.compose.vector` with Compose pixel offsets or a caller-owned world type. Pass a new source key when the data or theme changes and a new pose key when the camera moves. Keep both keys stable while additional tiles arrive.

```kotlin
val history = LabelHistory<String, Int, Offset>()
val layout = VectorLabelLayout<Offset>(100, 100, { it }, { it })
val visible = mutableListOf<LabelCandidate<Offset>>()
val draws = layout.place(
    listOf(LabelCandidate("Tokyo", Offset(50f, 50f), 1f)),
    previous = history.anchors("cities", 1),
    accepted = { name, _ -> visible.add(name) },
) { text -> textures[text] }
history.present("cities", 1, visible)
```

Here `textures` is a caller-owned map from text to a premultiplied `TextureImage`. Submit all strips of a name together and reserve their bounds when placing icons. [Executable cases](mir-compose/src/commonTest/kotlin/bes/max/mir/compose/vector/VectorLabelLayoutTest.kt) cover measurement, roads, forks and priority history.

## Extrude a footprint with holes

Pass simple rings in world coordinates with the closing point omitted. With a zero base, walls follow each ground sample. Roofs use the highest sampled corner plus the requested height. Color the faces according to `roof`. Preserve consistent ring orientation when using one-sided materials.

```kotlin
fun square(a: Double, b: Double) = listOf(
    ScenePoint(a, a), ScenePoint(b, a), ScenePoint(b, b), ScenePoint(a, b)
)
val faces = extrudeRings(listOf(square(0.0, 1.0), square(.25, .75).reversed()), 0.0, 8.0, 256) { it.x }
```

[Courtyard tests](mir-core/src/commonTest/kotlin/bes/max/mir/graphics/RingExtrusionTest.kt) verify area, wall count, narrow strips and atomic rejection when the complete mesh cannot fit.
