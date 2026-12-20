# Coordinates and Raster Renderer

Mir renders Bmaps maps on Android and iOS. `core:map-engine` owns Web Mercator conversion, the raster API and platform surface adapters. The [online constructor](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) and [offline viewer](13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-rendering-and-lifetime) supply different tile sources to the same renderer. The deterministic constructor sample remains a debug fixture.

## Coordinates and coverage

`WebMercator` implements the existing `CoordinateTransformer` for EPSG:4326 and EPSG:3857 inside the square tile world's coverage. Longitude is -180 through +180 degrees; latitude is ±85.0511287798066 degrees. Unsupported CRS, non-finite coordinates, and positions outside coverage fail explicitly. The Phase 9 display transformer additionally uses bundled PROJ data for geographic 2D EPSG:4326, EPSG:4284 and EPSG:9475.

`normalized`, `geographic`, `tileAt`, and `tileBounds` convert between geographic coordinates, the unit square, and canonical top-origin XYZ tiles. At +180 longitude and the southern edge, point lookup chooses the last tile; -180 chooses the first. Internal edges use floor ownership. These endpoint rules do not silently clamp unsupported coordinates.

`splitBounds` splits an antimeridian-crossing selection into west-to-180 and -180-to-east rectangles without sorting away the crossing. Zero-area or out-of-coverage bounds fail. Rendering does not automatically repeat the world or join crossing regions; callers explicitly handle the split.

Floating-point geographic/tile conversions support levels 0–52; higher levels return null because Double cannot reliably distinguish every tile boundary. Integer tile addressing supports levels 0–63. These are numeric representation limits, not an application zoom-18 cap. [OSM's coordinate formulas and Hachiko example](https://wiki.openstreetmap.org/wiki/Slippy_map_tilenames) supply independent fixtures.

## Raster API and engine limits

`RasterMap` accepts decoded [MapVectorTile](../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/MapVectorTile.kt) batches with normalized bounds. Supply at most 4,096 candidates with at most 256 in the rotated coverage window. The adapter projects in double precision before packing float vertices. It admits paths and markers first, then inserts all vector draws between raster and foreground if they fit the remaining quad, texture and upload budgets. Otherwise the frame omits this layer. Path hit ranges shift with the insertion. Vector features themselves are currently display-only.

Features configure the map through `core:map-engine`. Camera, tile and event contracts stay independent of the native graphics binding.

- `TilePyramid` describes an inclusive source range, `Long` column and row origins, positive `Int` tile counts at the base level and a square tile side of 1–4096 pixels.
- `MapViewport` holds a normalized center within that rectangle, a scale relative to fit and clockwise rotation in degrees. Rotation defaults to zero.
- `RasterMapConfig` sets the initial viewport, display scale limits and interaction policy. A nonempty `availableLevels` set restricts reads to the listed levels within the pyramid. Omitting it allows the whole range.
- `RasterLayer` provides a stable ID, visibility, opacity and a suspending factory for an independently owned source. Visible layers with positive opacity share a matrix and supply matching PNG/JPEG or MVT tiles. An empty layer list supports a vector-only map.
- `MapEvent` reports viewport changes, taps, tile reads and display failures. `positionOf` and `coordinateAt` convert regional map positions to and from geographic coordinates.

`WorldTileCoverage` checks absolute XYZ rows and columns over the requested integer range. `TilePyramid.sourceKey` accepts nonnegative `Int` or `Long` local offsets and checks parent coverage before forming the absolute key. Level 63 can be addressed without representing the full tile count as a signed integer. Geographic conversion remains limited to level 52.

Mir computes the fit scale from the measured layout and the highest level’s pixel dimensions in `Double`. The full pixel width can exceed `Int.MAX_VALUE`. For example, a 256-pixel world pyramid rooted at level 0 can reach level 23 without a moving window. Base tile counts still have to fit `Int`. A full world rooted at level 1 needs two columns and two rows. A single column and row describe only one base tile.

The effective maximum scale is the configured maximum or, by default, twice the native pixel scale expressed relative to fit, bounded below by the configured minimum. Display scale and source level are independent. The planner uses actual coverage, available levels and the per-frame budgets below.

A screen ViewModel runs `RasterMapRenderer` in its scope. `RasterMap` reports measured size, binds the Compose frame clock, observes scene state and delegates the surface and ordered overlays to [MirSurfaceMap](../mir/GUIDE.md#overlays-on-a-native-surface). Bmaps chooses the camera, marker admission and gesture policy. Only Compose markers enter the measured overlay. The GPU path and the overlay share the same camera and hit-test owner. Mir owns the physical-pixel frame, texture slots and vertex packing. Platform adapters own the texture context and its lifetime. Removing the composable can release the native surface while the ViewModel retains the logical session. Leaving the navigation entry cancels the runner and releases sources. This retention lasts only for the lifetime of the owner.

A mutex serializes runner ownership. A change to content or positive layout dimensions cancels and joins the old tile session before its replacement opens. Zero-size layout reports are ignored. Resizing retains the pose for unchanged content. New content supplies an initial viewport. Owners check event generations and the renderer rejects commands targeting a retired session.

`MirTileFrames` shares four read permits across the active grid and refinement. Online sources also obey [provider concurrency and pacing](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md).

## Experimental Mir renderer

Mir with bgfx is the standard renderer for debug and release. No `mir.renderer`, `mir.mobile` or `mir.samples` property is required by Bmaps. Prepare the [pinned graphics sources](../mir/GRAPHICS.md#pinned-inputs) before the first native build. From the repository root, the helper below downloads missing archives and invokes the offline verifier. Renderer builds without a host `shaderc` use the checked-in shader variants after CMake verifies their hashes, source inputs and dependency lock.

```sh
python3 -B scripts/ci/prepare_mir.py
./gradlew :androidApp:assembleDebug
python3 -B scripts/check_mir_apk.py androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

The debug APK checker resolves Bmaps and Mir DEX references and looks for the [Android raster JNI names](18_LICENSING_AND_PROVENANCE.md#signed-release-procedure) in `libmir.so` for all four ABIs. Inspect the final package after changing native bindings. A static check cannot establish successful loading or frame delivery.

The online constructor, offline viewer and vector-only activity map disable gesture rotation by default. Camera restoration and navigation can still set a bearing. When a host opts into `MapInteractions.rotation`, a four-degree threshold filters unintended twists during a pinch. Releasing within two degrees of north restores north-up. Touch and controller commands interrupt inertia.

Use `MapCameraSnapshot.screenPosition` and `mapPosition` for anchors and picking in physical pixels. `visibleWindow` is the unrotated map rectangle used for scale. `coverageWindow` encloses the rotated viewport for tile and object queries. The camera rotates raster content and path geometry about the viewport center. Marker anchors follow their original map locations. Artwork stays upright unless its pose specifies a rotation. Directional navigation markers account for the camera angle.

Surface identity follows renderer and content generation across layout changes. The default ViewportInside policy constrains each moving axis to the larger of the map and viewport extents. CenterInside permits the crosshair to reach any edge at any scale. Offline maps also enable elastic overscroll. Pinching recomputes bounds at the destination scale. Holding a covered position uses the rotated camera at touch down. The offline viewer supplies the saved rotation opt-in directly to the gesture recognizer without rebuilding the scene.

The platform adapters submit ordered premultiplied RGBA quads with at most 64 texture slots and 8 MiB of uploads per submission. The slot cache keeps neighboring images with a 32 MiB retention target and reuses the largest unused textures under pressure. Swap-chain resize preserves sampled textures. Context loss invalidates all slots.

Planning uses `Long` offsets and prefers the closest available level that fits 48 tiles and 6 MiB, reserving room for geometry. The decoded cache retains at most 96 tiles and 12 MiB. A single visible layer can refine fully visible tiles one level after 120 ms of camera rest. Four child tiles form a 2×2 texture. The page cache retains up to 16 MiB plus bounded parent previews. Pages larger than 6 MiB and missing child groups use the preview. Clipped parents retain cached pages but do not initiate new refinement reads. Each page replaces its parent in place, preserving opacity. The shader clamps filtering at internal tile boundaries. A theme-colored quad covers space outside the map.

Mir reprojects the displayed grid from its source camera on each gesture update. Zoom buttons interpolate log scale over 240 ms on the Compose frame clock. A further tap adjusts the pending destination and a gesture interrupts it. Level selection uses a 0.125-level margin and reserves one eighth of the tile limit on promotion to reduce oscillation. During replacement, opaque raster tiles already on the GPU can cover incoming tiles until their reads settle, then fade out over 120 ms beneath geometry. Translucent content switches without stacking alpha. A cold cache or exhausted slot or draw capacity skips the extra pass. No outgoing image is uploaded for the fade. A session can also retain one wider opaque preview grid (up to 6 MiB). When a pinch exposes the edges before the next level is ready, this overview is projected behind the detail grid if the combined submission fits the upload, slot and draw limits. The next settled view replaces an overview magnified more than 32×, including after a jump from world view to the initial location. Settled missing tiles remain authoritative.

As an opaque single-layer grid fills, newly loaded textures and overview pages appear at 12% opacity and fade independently to full opacity over 120 ms on the frame clock. The animation changes quad opacity and reuses the texture. A higher-resolution replacement inherits its preview’s progress. An eligible wider backdrop remains available through the last fade within the existing budgets. Cached draws in the first plan, zoom and palette replacements, translucent grids, triangle batches, indexed rendering and inspection bypass this arrival effect.

Overview jobs are dispatched from the viewport center while retaining layer and draw order. For dense vectors the native painter filters the 512 px reference before returning the requested edge. Overview cells skip the separate 256 px upload preview, names and inspection data. Invalid reductions fail before decoding. If the native painter rejects a valid reduction, Canvas supplies a full-size image without a preview. Page assembly box-filters that image just like a raster source. Cancellation is checked between source cells even when a read returns no image.

If the lowest level exceeds the preview budget, Mir groups tiles into aligned pages and box-filters premultiplied pixels into one texture per page. It tries 2×2, 4×4 and 8×8 groups first. For reductions of 16, 32 or 64 the planner tries 6×6, 12×12 or 24×24 groups respectively when the entire matrix fits the page count. Otherwise it keeps 8×8, 16×16 or 32×32 groups. This limits time to the first complete page while keeping alignment stable on pan. The planner includes the sampling factor in the page cache key and keeps the 48-page and 6 MiB limits. Partial edge groups preserve their geographic extent. Failed tiles leave healthy neighbors visible and only failed reads are retried. Coverage beyond that bounded overview or a tile size incompatible with the required stride can still leave the frame blank. A camera change keeps outstanding reads for visible addresses and cancels displaced ones. Completed images enter the cache immediately. A missing tile stays suppressed while visible. After a read or decode failure a viewport change can arm one retry with delays of 250, 500 and 1000 ms, up to three retries per continuously visible address. Leaving the plan resets the limit. During zoom the adapter can retain the complete previous frame while it covers at least as much area as the pending replacement. It chooses one frame to avoid doubling translucent layers. Continued panning limits the wait for partial images to 500 ms.

In the offline viewer, a change of native cluster ownership brings the destination marker from 76% to full opacity over 160 ms. The first frame already carries the starting opacity. This also applies when a visible Compose marker hands off to native artwork. Returning to Compose clears the effect. Panning new markers into view does not trigger it. The pose offset, hit target and selected Compose content stay unchanged. Disabling system animations skips the effect.

### Online vector detail

The [OpenFreeMap source](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) requests MVT only through z14. For display levels 15–17, four parent cache slots share encoded z14 responses across neighboring children. Mir returns [normalized contours](../mir/README.md#vector-tile-decoding). Two workers use Mir’s native CPU scan converter to project the requested fragment into 512 px textures. When it declines the tile, Compose Canvas draws the same decoded contours. Both paths generate a 256 px preview from the final RGBA bytes. At z13 buildings and line names become eligible. Road casings and centers widen together by display level through z17. Point names use half-open ownership. Closer views redraw existing geometry without adding server data.

**High detail** is the initial setting. The top-right chip switches the active renderer to **Economy** and back while keeping the camera and tile source alive. High detail admits up to 24 tiles, Economy up to six. Both use a 32 MiB decoded cache, 256 px previews and the normal 8 MiB upload cap. Actual detail depends on viewport size and tile alignment. The setting lasts for the renderer lifetime. **Night** switches the dense vector palette independently of the system theme. Both controls keep the active source session and camera. Day and night have separate decoded image keys within the same byte budget. An uncached palette may read tiles again. The controls reset with a new renderer. [Downloaded OpenFreeMap areas](12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas) use the same path renderer and detail control in automatic mode with a single active vector layer. The highest saved level supplies up to three extra display levels. Its tile envelope defines the fixed footprint in the base grid. The planner intersects visible coverage with this footprint. Before camera rotation, the viewer clips the current grid, outgoing grid and overview to the same rectangle and adjusts texture coordinates. Labels must fit within that rectangle. The camera center and tap lookup use the same bounds. Minimum scale fits this footprint to the current layout within the configured scale limits. An explicit level stays fixed. Raster sources and standalone imports retain their own budgets.

### Vector diagnostics and inspection

In a build with `-Pmir.lab=true`, open the information button on an online vector map or a downloaded automatic vector map. Closing settings keeps inspection active. Exit diagnostics to restore CPU drawing, all categories and ordinary map taps. Changing maps clears the selection. The ordinary build omits these controls.

Enable **Experimental adaptive inertia** in diagnostics to compare release motion. Closing settings retains the choice. Exiting diagnostics resets it. The ordinary build and new sessions use exponential decay. Both paths use the same velocity tracker, 50 px/s release threshold, camera bounds and interruption handling. Drag and pinch tracking are unchanged. The experimental path samples a [Mir trajectory](../mir/GUIDE.md#gestures) using release speed in dp/s. Slow gestures coast less and fast throws can travel farther. The curve stops within two seconds. Its calibration is provisional.

CPU draws the reference textures. Indexed requests geometry for the same tiles and retains the CPU images for fallback. Split uses a single camera and clips the indexed comparison to the right half. Clipped tiles, previews, translucent draws, highlighted textures and failed geometry allocations can use CPU pixels on both sides. A palette change fades the previous opaque grid over 120 ms. The settings report submission time, indexed payload bytes, uploads and indexed/fallback counts where available. Pacing needs presentation capture. GPU time is unavailable. Neither the submission timer nor the geometry counters measure total rendering cost.

On Android bgfx, open **A / B** on a downloaded automatic vector map to repeat the same extent in two panes. Drag or pinch either pane to move their shared camera. A uses reference textures above or to the left. B requests indexed geometry with texture fallback. Single-view path changes are ignored while the comparison is open so both panes keep their draw paths and counters. Labels and icons share placements. Done or Back returns to the viewer. During diagnostics, Android logs sampled submission counters under `MirVectorLab`. In paired mode timing covers both panes and the fallback count refers to B. Use separate full-screen runs for performance comparisons.

Inspection reuses decoded sources within a session (24 entries, 24 MiB estimated source charge). The image cache can retain an additional 32 MiB of estimated source data for inspection. Eviction drops metadata independently of the pixels. Active frames, selection, draw lists and temporary decoding allocations are outside these cache budgets. Excessively large or unsupported tiles can display without feature data.

Road labels can span compatible fragments. Ambiguous joins keep a local anchor. Labels have placement priority over icons. The seven POI categories share two 68 × 68 RGBA pages. Placement considers up to 2,048 eligible centers and accepts up to 64 icons. A tap checks the submitted icon artwork and then the displayed vector fills and strokes in reverse order. A selected line or polygon is highlighted on its tile. Feature details show the source layer, optional ID and properties. Selection requires the latest successful submission for the current overlay frame. This check cannot establish physical scanout.

### Offline vector tiles

The [built-in style](../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/OfflineVectorStyle.kt) supplies ordered fills for ocean, land, landcover, landuse, park, water and building. It strokes waterway, boundary, transportation and road. Unknown geometry layers are ignored. Point features may supply a UTF-8 `name`. The app uses this packaged style for [imported MVT](19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset). External JSON styles and arbitrary feature inspection are outside this profile.

The ordinary viewer reads tile bytes through the same bounded session as imagery. Mir decodes and tessellates on a worker. For a single opaque layer, up to 1,024 triangles per tile go directly to the GPU quad stream. The scheduler admits at most six 512-pixel tiles. Denser tiles, overview pages and composited layers use a bounded scanline fill cached as RGBA before texture upload. The profile admits up to 16,384 triangles per tile, subject to the [geometry and work limits](../mir/README.md#vector-tile-decoding). Widths are in tile pixels.

Names follow the displayed tile grid through zoom fallback. The viewer projects their centers through the camera and keeps point labels upright at 16 sp below z8, 15 sp below z13 and 14 sp thereafter, clamped to 12–64 physical pixels. Named lines use the longest owned segment and rotate with the camera, reversing the axis to keep text readable. A run must fit the segment with eight pixels of clearance. Each line name appears at most once per frame. Curved text and cross-tile line stitching remain unsupported. It tests at most 32 visible candidates for up to 12 non-overlapping labels per frame. The previous frame’s visible names take priority when the same text reappears within four screen pixels of its reprojected anchor. The viewer always uses the new anchor and opacity. A 64-entry, 2 MiB least-recently-used texture cache and a 1 MiB per-frame label limit share the normal graphics budgets. The viewer retains two immutable pages of shaped runs with transparent gutters, up to 1 MiB per page. Reordering or removing runs can reuse a page. Single labels and runs that cannot fit together use individual textures. Paths and markers take priority. Grouped overview pages omit labels.

### Mir Lab offline comparison

On the bundled Blue Marble world, select **Vector grid** to overlay four MVT tiles at level one. Two original encoded fixtures describe the northern and southern hemispheres. Each repeats across both columns. The translucent fill covers the tropics, gold strokes mark the equator and both tropics, and the grid steps by 15° latitude and 30° longitude. Zoom across the equator and prime meridian to check adjacent edges. The toggle starts off and is hidden on user maps.

The **normal** profile is the default for Debug and Release. It excludes the Mir Lab implementation, diagnostics entry, string tables, sample map and photos. The **lab** profile enables them. Both use the same application ID, so installing a compatible build replaces the previous profile.

Run these commands from the repository root with the usual Android SDK and JDK, or Xcode on an Apple silicon Mac. The helper builds locally and checks the package. It does not install or upload anything.

```sh
python3 -B scripts/build_mir_profile.py android
python3 -B scripts/build_mir_profile.py android --profile lab
python3 -B scripts/build_mir_profile.py ios
python3 -B scripts/build_mir_profile.py ios --profile lab
```

Append `--configuration Debug` to any command for a debug build or `--dry-run` to print the command and output path. Release is the default. Android copies the verified APK to `build/mir-profiles/<profile>/<debug|release>/`. The current Android Release configuration signs with the debug key. Use the [signed release procedure](18_LICENSING_AND_PROVENANCE.md#signed-release-procedure) for distribution. The iOS helper builds a simulator app under `build/mir-profiles/<profile>/DerivedData/Build/Products/<configuration>-iphonesimulator/Bmaps.app`.

For direct builds use `./gradlew -Pmir.lab=false :androidApp:assembleRelease` or change the value to `true` for Lab. In Xcode add the user-defined build setting `BMAPS_MIR_LAB` with literal value `true` for Lab or `false` for normal, or pass it to `xcodebuild` for a single build or archive. An explicit `-Pmir.lab` wins, followed by `BMAPS_MIR_LAB`, then the stored Gradle property `mir.lab`. Without any setting the profile is normal. Use separate Derived Data directories when switching Xcode profiles to prevent stale resources.

The library entry opens a packaged Blue Marble map with 341 JPEG tiles at levels 0–4 and four example photographs. Image credits are available in the control bar. Help includes a walkthrough in English and Russian. The source menu also lists ready packages from the first library page. Lab opens the first region of an aligned package with a drawable Mir pyramid and restricts reads to its downloaded levels. The package stays local. Route edits and test objects belong to the lab session.

Single shows the selected marker mode. Split uses Mir in both panes. The primary pane uses the requested mode. The secondary uses Compose markers for a Native or Hybrid primary, and Hybrid markers for a Compose primary. Each pane has its own renderer and tile readers. A shared camera accepts pan and pinch from either pane, button commands and timed replay within their common scale range. Portrait stacks the panes and landscape places them side by side. The primary pane owns the native surface. The secondary presents Mir quads through Compose Canvas to avoid competing for that surface. Its label identifies the preview. It does not measure native GPU presentation or reproduce native texture admission and fades. The navigation entry retains the workspace across layout changes. Leaving releases readers and the package.

All markers opens in Hybrid mode with 1,000 objects. Mir renders 34 dp pins, four single photos and three composite markers. Compose animates two cards. The examples have fixed coordinates. Reset returns to the starting view. Only the track cursor follows a route. Mir Lab and the package viewer enable a 24 dp picking radius around the transformed center of GPU markers. Direct hits win, followed by the nearest center, with drawing priority resolving ties. The default interaction policy uses exact picking. Composite photo cards support horizontal paging and arrow controls across four named images. Map gestures attach to the map beneath the card.

Each marker layer retains one query. A small edit can patch a complete result in draw order. Overflow, camera changes or larger batches require fresh traversal. Each Mir pane owns its projected geometry for the current renderer generation. Moving cameras defer pin indexing until a pose repeats. Texture admission and hit ownership are checked again on every frame.

The Android and iOS adapters reuse geometry buffers for synchronous submission. Unchanged, fully submitted frames skip surface updates. A replacement session, modified content, viewport motion or partial texture staging resumes work. Switching diagnostics observes subsequent submissions without manufacturing an idle frame.

With clustering off, Dense points and All markers can index 100,000 records in Native or Hybrid mode. The geometry budget is shared with paths and capped at 10,000 quads. Compose mode and other unclustered marker scenes use a stable prefix of up to 1,000 objects with a 160-object viewport limit. Unclustered markers already in the viewport keep their slots while they move. The interface labels sampled workloads and omitted objects. Automatic detail uses zoom thresholds with hysteresis. Dots, pins or detailed artwork can be requested explicitly. The navigator and edit handles retain their identity.

With clustering on, each pane queries the full catalog on a worker thread. The live cursor is separate, selection is excluded from grouping and the showcase preserves its special markers. The grouping diameter starts at 56 dp or higher for dense scenes and grows if the query exceeds the display budget. The omitted count includes members of any undisplayed groups. Tap a group to focus the camera, open a fan or show its member list. Automatic expansion uses the fan when zoom cannot separate a small group and a list when the fan cannot fit. A selected marker opens an anchored card. Dismiss it by closing the card or tapping the map. Splits start at the displayed parent and merges move the surviving badge from a displayed member. Reversals resume from sampled poses. Only current IDs draw and accept taps. Changes of detail animate scale and opacity around the real anchor, preserving custom Compose content. A bulk detail change samples up to 10,000 candidates in the viewport. Pausing, editing or disabling system animations settles the transition immediately. The live cursor stays independent.

Use Single for performance observations. The scripted run requests ten workloads with one second of warmup and four seconds of sampling each. The report measures Compose frame intervals. Compare actual admissions, marker mode, pane layout and refresh rate before interpreting the results. Stats distinguishes submission and presentation. Android requires external display evidence for the Mir surface. Metal observations require actual drawable timestamps. Missing evidence cannot establish frame delivery.

The lab compares marker presentation policies. Native uses GPU artwork, Compose uses live marker content, and Hybrid mixes them. Expanded content or Compose badges can make the effective mode Hybrid. Inspect the reported mode and admission counts for each pane. Ordinary maps retain their own [saved object hierarchy](15_ANNOTATIONS_AND_GEOJSON.md#compact-map-object-clustering) and have no renderer selector.

Check the final packages with `python3 -B scripts/check_mir_lab_assets.py --expect lab --require-ui <apk> <app>` and the standard build with `--expect normal`. Run `python3 -B scripts/check_mir_lab_archive.py <archive> --build <number>` on macOS before distribution export. Check the actual distribution signature and TestFlight status separately. The normal check rejects Lab media, diagnostic tables, Lab keys in shared Compose tables and known Lab code markers in DEX and iOS binaries. If package verification fails, the iOS helper moves the rejected bundle to a separate `unverified-*` directory beside the product and reports its location. Marker scanning supplements the source set checks and cannot prove that all optimized diagnostic code is absent.

### From Mir Lab to standalone Mir

| Explore in Mir Lab | Reproduce in a small standalone scene |
| --- | --- |
| [Camera controls](../feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabCamera.kt) and an off-center pinch | [Replay a combined gesture](../mir/COOKBOOK.md#gesture-replay) |
| [Track cursor and timed movement](../feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabScene.kt) | [Keep the cursor independent](../mir/COOKBOOK.md#live-navigation) and [animate its route](../mir/COOKBOOK.md#animated-route-and-cursor) |
| [Cluster expansion and detail changes](../feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabDetail.kt) | [Choose a clustering strategy](../mir/GUIDE.md#clustering) |
| [Photo cards, glyphs and callouts](../feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabArtwork.kt) | [Scope custom content to one layer](../mir/COOKBOOK.md#compose-selection) |
| [Benchmark measurements](../feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabBenchmark.kt) | [Compare like-for-like frames](../mir/GUIDE.md#performance) |

Mir Lab uses the Bmaps map adapter. The cookbook isolates each behavior in the Mir scene API with no application dependency.


## Ownership and failure handling

`RasterTileSession` owns opened sources and active read jobs. Partial initialization closes already-opened sources. Disposal cancels and joins reads before closing each source, continuing after a close failure. Suspending cancellation propagates. The renderer clears the camera and cancels outstanding commands when a session retires.

Surface acquisition and screen recovery have separate limits. A known busy owner signals a stop attempt to wake a waiting surface. An external owner cannot signal this host, so the surface retries at 250 ms intervals, up to eight times. Acquisition or a new session resets that count. A retired surface cannot report failure for its replacement. Android’s automatic backend policy can recover from Vulkan to GLES. iOS recreates the Metal surface.

The online and offline ViewModels use `RendererRetryBudget` for initialization failures. Each allows two automatic Mir restarts. The budget resets when at least 30 seconds have elapsed since the last accepted restart. A third failure within 30 seconds of the second restart leaves a recoverable display error. Manual Retry resets the budget. Tile read failures follow the separate address-level policy above. See [online recovery](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) and [offline recovery](13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-rendering-and-lifetime).

The session checks the encoded size (at most 2,000,000 bytes), PNG/JPEG signature and tile dimensions. `TileLoaded` means the payload passed validation. A missing tile emits `TileMissing`. A failed read or rejected payload emits `TileFailed`. Pixel decode can still fail after validation. `MirTileFrames` checks decoded dimensions and RGBA length and handles decode failure as a failed tile without another feature event. The 64-entry event channel drops the oldest event on overflow.

The sample alternates generated PNG/JPEG tiles and makes no HTTP requests. Its ViewModel reports persistent sample errors as state. Global DI contributions are public so the umbrella can discover them. iOS debug builds accept `--preview-map` to open the constructor for repeatable simulator smoke checks; release builds ignore it.

## Renderer reference

See the [Mir composite and platform linkage](3_MODULES.md#mir-composite-build), [graphics preparation](../mir/GRAPHICS.md#pinned-inputs) and [Mir source and host checks](../mir/README.md).

## Phase 8 vector overlays

`RasterMap` accepts `MapMarker` values or a `MapMarkerLayer`, `MapPath` values, composable marker content and a selection callback carrying the local map position. Mir draws strokes, translucent polygon fills and admitted GPU markers over the raster. The adapter reserves pin capacity before tessellating paths. Picking uses the emitted geometry, including the displayed portion of a path truncated by the 10,000-quad limit. Plain GPU pins use a tinted disc. Artwork pins use a raster image, anchor, pose and coverage mask. Compose markers draw above the native surface and take precedence on taps. The viewer owns geographic annotations, edit history, visibility and validation.

The renderer exposes the latest `MapCameraSnapshot` with session and content generation, pyramid, viewport, measured layout, fit scale, scale limits and visible window. The camera flow clears on retirement. Consumers project against the current snapshot.

`RasterMapCallout` projects the map anchor through the current camera and places a Compose box at the rounded screen position. The viewer chooses offsets, visibility, dismissal policy and animation lifetime. A card handles taps within its own bounds and can remain composed through an exit animation. Multiple callouts can have distinct IDs.

`RasterMap` observes gesture starts on the initial pointer down outside callout cards without consuming map input. Its long-press observer waits for further pointer events only while pointers remain pressed; an already observed release completes that gesture instead of absorbing the next one. This lets the viewer dismiss a selected-object callout as soon as a following pan starts.

## Phase 9 PROJ integration — 2026-09-29

The selectable geographic systems are WGS 84 (EPSG:4326), SK-42 / Pulkovo 1942 (EPSG:4284) and PZ-90.11 (EPSG:9475). Their geographic 2D definitions are present in [PROJ's EPSG-derived database](https://github.com/OSGeo/PROJ/blob/master/data/sql/geodetic_crs.sql). SK-91 is superseded. EPSG:4284 is not a zoned Gauss–Krüger projected CRS. Web Mercator remains the renderer's projection and existing compatibility path, while these three systems define the new display selector.

The source implementation uses PROJ's C API behind a session-based adapter, via Android JNI and iOS cinterop. Native handles stay private, calls are serialized per session, operations are reused, and sessions release contexts and operations on close. The native module uses convention plugins and catalog-pinned source archives; only `:shared` generates an iOS framework. PROJ's SQLite symbols are isolated from other SQLite users with a separately compiled, renamed SQLite amalgamation.

The matching `proj.db` is embedded in the native library resources. Runtime networking is disabled. Candidate operations that require grids are excluded, so the currently supported offline subset needs no separately bundled grids. PROJ documents its [resource requirements](https://proj.org/en/stable/resource_files.html) and [cross-compilation setup](https://proj.org/en/stable/install.html).

Use full EPSG CRS identities rather than ellipsoid-only PROJ strings. The adapter normalizes axis order with `proj_normalize_for_visualization` so application x/y stays longitude/latitude in degrees. It selects the most accurate candidate whose area contains the point, prohibits ballpark operations, requires a documented nonnegative accuracy, and excludes operations requiring unavailable grids. It returns explicit missing-operation/out-of-area errors rather than substituting identity. These controls are specified in the [PROJ C API](https://proj.org/en/stable/development/reference/functions.html).

The public display scope is 2D. For a time-dependent operation requiring coordinate time, the adapter supplies the PZ-90.11 reference epoch 2010.0 and retains it in operation metadata; the compact viewer widget omits epoch labels. DEM heights remain orthometric values in the dataset's own vertical reference, not ellipsoidal inputs to a horizontal conversion. Do not infer survey-grade accuracy from angular display precision.

The source implementation also adds a Preferences selector for the three geographic systems and transforms the WGS 84 map center before formatting the viewer readout. Format selection applies to all three. A legacy EPSG:3857 preference remains supported.

## Device-position overlays

`currentLocationOverlays` projects the original geographic fix into the active pyramid. A centered blue marker and noninteractive geodesic accuracy polygon follow the rotated map. The polygon is clipped to the tile rectangle. The constructor uses native location artwork. The viewer can use a native dot or course arrow and keeps Compose markers for assistive navigation. Dateline longitudes are unwrapped around the fix before clipping. Location sensor ownership stays in `core:location`; the renderer has no dependency on that module. `MapPath.clickable` defaults to true for existing annotation behavior. `scaleAtZoom` converts an absolute source level to fit-relative camera scale and clamps to renderer limits. See `20_CURRENT_LOCATION.md`.

Coordinate-session cancellation checks run after mutex acquisition and before/after the synchronous native transform. A cancelled call cannot publish a result or begin another transform after waiting for the lock. An executing native call is allowed to finish safely; session close remains serialized. The viewer separately conflates pending center/preference inputs, waits 120 ms before lookup, and guards publication by lookup version; see `17_ELEVATION_READER.md`.

## Activity vectors and camera

Viewer-owned TrackMapLayer supplies separate planned, recorded-return, preview, selected-edge and recorded strokes through MapPath. Geographic segments remain independent; clipping retains edges crossing the regional rectangle. Date-line crossings and unsupported Web Mercator coordinates split display. Clickable package-route previews reopen their selection card; all route pages for the open map can be rendered independently of list paging. Display budgets never replace stored/navigation geometry.

The core adapter reports a pan beyond touch slop separately from the initial touch that can dismiss a callout. Viewer presentation controls free-area following, cancellable camera movement and explicit Return to position, within package coverage. A tap/zoom button does not permanently disable following. The location marker supports the viewer's navigator-arrow presentation without moving recording policy into the renderer. Detailed camera/arrow behavior belongs to [document 22, section 8.10](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui).

## Package-free activity viewer

RasterMapRenderer.setContent accepts zero raster layers. Its map/camera/vector session uses a neutral themed background without a tile-source factory or simulated raster results. The package-free viewer supplies a global level-0–18 Web Mercator pyramid. Activity details can fall back to this map or explicitly fit the full path without raster coverage constraints. Selectable recorded strokes retain source sample IDs and share measured-time selection with charts; Web Mercator/date-line clipping limits remain explicit. Initial geometry fit is presentation-owned and does not restart sensors.

Activity UI/display limits belong to [document 22](22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing); its [status section](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence) records test results and interface limits.
