# Mir and Bmaps ownership audit

Source snapshot `1b6c20dc`, 2026-12-22. This is a review and proposed sequence. The [module registry](../3_MODULES.md#4-core-layer-infrastructure-shared-ui--data) and [renderer contract](../9_MAP_ENGINE.md#map-api-and-engine-limits) describe shipped responsibilities. The [implementation plan](../5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance) tracks acceptance.

## Stage 9.1 recheck

The findings below describe the **original snapshot**. The [current status](../5_IMPLEMENTATION_PLAN.md#rendering-ownership-and-correctness) records verification. The adapter now delegates label placement, priority history, planar projection, quad tests and ring triangulation. Surface callbacks retain distinct submission tokens. Inspection reads the staged frame and projection from one accepted record. The original source-identity and icon-quad tests still apply. The adapter checks combined budgets again on every insertion. User vectors precede optional icons in resource admission.

After the first ten steps the same count gave 66 common files, 42 edges and 15 reciprocal pairs. After the integration split the common set has **75 files, 40 explicit import edges and zero reciprocal pairs**. The [package checker](../../scripts/engine_dependencies.py) also checks indirect cycles across production source sets, including Kotlin in Java source directories. It scans Kotlin tokens for imports and fully qualified package references. It does not resolve symbols or judge whether an algorithm belongs in Mir.

[Module ownership](../3_MODULES.md#4-core-layer-infrastructure-shared-ui--data) puts the UI and renderer orchestration in integration. The root contains shared map contracts. A tile request pairs the camera with rendering options. A surface supplies height at the current window and layout. Production tilt and previews share perspective admission. Preview choices belong to the renderer across content changes, so a change of content does not silently reset an active comparison. The [distribution check](../23_CI_CD.md#test-jobs) exercises separate source archives.

Remaining design questions include marker indexing, package validation through visual style and the full stream migration gate. API baselines do not establish functional parity. Physical iOS performance and release distribution remain outside this evidence.

## Decision

Keep the composite build, CPU vector default and bgfx. Start with **visibility and submission evidence** in the existing adapter. A replacement scheduler or a wholesale move of `map-engine` into Mir would preserve the current ambiguities. A standalone Mir consumer can already draw these primitives. It would have to reconstruct the rules that decide which ones survive a frame.

Two independent objectives need separate acceptance.

* **Library independence.** Can a clean checkout build and verify Mir with no Bmaps files? The portable and JNI slices below passed. Two integration checks still read files above the export root.
* **Reuse.** Can a second client obtain the same labels, transitions and picking without copying application code? Today the answer depends on the layer. The largest gaps are label placement, frame admission and tile presentation. Extraction requires the [M79 checks](NATIVE_MAP_RENDERER.md#stage-10-prepare-independent-maven-distribution-m79m80). M80 requires separate owner authorization.

## Why the boundary keeps moving

The dependency checks reject Bmaps imports in Mir and direct Mir imports in ordinary Bmaps features. They cannot detect a second implementation of a general algorithm in Bmaps. The current [MapView](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/integration/MapView.kt) coordinates per-frame selection, projection and admission in Compose. [MapRenderer](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/integration/MapRenderer.kt) owns both normal lifecycle and experimental controls. It is cheaper locally to add another branch to either file than to define the input, output and lifetime needed by a second consumer.

The package move improved discoverability. In the 62 production Kotlin files under `core/map-engine/src/commonMain`, the root and eight subpackages have **42 distinct directed import edges, 15 reciprocal pairs**. Eight areas are mutually reachable. Only `projection` lies outside that group. Count explicit imports beginning with `bes.max.bmaps.core.mapengine.`, collapse each endpoint to the first subpackage or root, and deduplicate ordered pairs. These are source dependencies within one Gradle module. They include imports of simple value types and do not establish runtime recursion.

Three dependencies are worth separating first.

* [MapCameraSnapshot](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/camera/MapCameraSnapshot.kt) carries vector mode, inspection flags and terrain. Vector placement in turn consumes the camera. Split the immutable view transform from content and render options, retaining a single revision for the frame.
* [MapVectorName](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/MapVectorName.kt) imports a texture conversion from [CompositionPreview](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/diagnostics/CompositionPreview.kt). Move the conversion next to the texture adapter. Ordinary labeling should have no dependency on a preview feature.
* [TileSession](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/TileSession.kt) knows about vector decoding, profiling, source access and budgets. Separate source outcome mapping from painting. Leave cancellation and capacity under the same owner.

## Visibility findings

### P1. A tile can keep pixels after losing its features

[MirTileFrames](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt) lines 464–489, 638–666 and 754–769, [VectorInspection](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorInspection.kt) and [CityGeometry](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/terrain/CityGeometry.kt) establish the following path.

1. The image cache charges decoded inspection sources separately. Under the 32 MiB inspection budget, eviction clears `inspection` for all children of the selected parent. Their images and names can remain.
2. A cached image with an empty retry list counts as a hit. Missing inspection metadata alone does not queue work for that address. The separate source cache can only help when the read/prepare path runs again.
3. Frame creation emits the base draw and independently adds names. Only entries with inspection data populate `scene.inspected`. Lab POIs and building parents both depend on that list. Ordinary labels can survive the loss.
4. [DenseVectorImage](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/DenseVectorImage.kt) can also draw paths without a successful feature decode. Overview pages deliberately have different detail. These cases need different diagnostics.

This is a source-confirmed recovery gap. It is a candidate explanation for a populated base tile with missing POIs and buildings. There is no captured eviction trace for the reported Innsbruck transition. A replacement grid, pending parent data or a pending building calculation can produce a similar picture. [MirTileTransition](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/integration/MapRenderer.kt) tracks the displayed metadata separately from the retained textures in [MirZoomBlend](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirRenderer.kt). An empty metadata list on a blend input alone does not prove a visible loss.

**First test.** Force metadata eviction while the pixels stay cached. Pan away and back at the same detail, then replace the session during recovery. Assert one bounded restoration per shared parent, no stale publication, no unbounded retry of unsupported input and no loss of base coverage. Test transient pressure separately from a parent too large to retain. Reuse the current queue and parent sharing. Keep a compact placement input where feasible. Preserve rich properties only for inspection. Measure peak bytes including live frames before reserving additional memory.

### P1. Two independent admission decisions can hide visible content

| Probe against production methods | Observed result | Interpretation |
| --- | --- | --- |
| [PoiGrid](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/PoiGrid.kt) and [placePois](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/PoiLayout.kt), 2,048 × 2,048 viewport at z16, 16 px icons. Cluster food points at `(.0625 + i * .000001, .0625)` and put one more at `(.114, .0625)`. | With 2,047 clustered points two icons survive. With 2,048 one survives. Moving the extra point to `(.9, .9)` restores two. | The candidate cap is spent before collision. Interleaving helps different cells within one priority. It cannot protect the far end of a single cell. |
| Same cluster and distant point at `(.9, .9)` with category Other explicitly included. | Two icons become one at the same boundary. | The entire higher priority tier comes first. This also reflects the deliberate lower priority of Other. |
| [withVectorDraws](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirGeometry.kt) lines 658–674. Start with 63 distinct one-pixel textures and add one or two new textures. | One fits. Two return the original frame unchanged. | The extra page rejects the whole submitted list. [MapView](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/integration/MapView.kt) lines 181–185 submits names and POIs together. User vector commands are a separate insertion. |

These synthetic probes establish reachable outcomes. They do not measure their frequency. The 16,384-point preparation threshold selects a bounded fallback across the visible stream. It does not truncate input to the first 16,384 features. A switch of selection algorithm can still change winners. The [Bmaps z16 policy](../9_MAP_ENGINE.md#vector-diagnostics-and-inspection) avoids overview work. It cannot guarantee complete street coverage.

**First tests.** Repeat with shuffled tiles, 16,384 and 16,385 points, 55° pitch and one page of spare capacity. Assert a separated landmark remains eligible under a dense local cluster. Preserve a whole shaped label and its strips when a new icon page cannot fit. Never pick an omitted draw. Keep explicit work bounds. Compare spatial occupancy and frame times before choosing per-cell sampling or a second bounded pass. Admit complete features by priority before grouping accepted icons by texture.

### P1. Normal interaction depends on Lab state

[MapVectorLab](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorInspectionState.kt) lines 45–82 stores submission identity, staged graphics and the accepted projection. The [Android](../../core/map-engine/src/mirAndroid/kotlin/bes/max/bmaps/core/mapengine/render/MirGraphicsSurface.android.kt) and [iOS](../../core/map-engine/src/mirIos/kotlin/bes/max/bmaps/core/mapengine/render/MirGraphicsSurface.ios.kt) surfaces call `lab.confirm`. [MirInteraction](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirInteraction.kt) lines 195–211 uses submission identity for styled strokes. Ordinary marker and simple path hits follow different paths. Inspection additionally checks frame identity and the actual icon quad. An icon miss may legitimately select a polygon.

Move accepted frame state to the production surface session. Keep one coherent record of source identity, surface generation, accepted projection and the draw references needed for picking. Let Lab observe that record and own the selection panel. Preserve Compose marker semantics. Consent to submit a frame does not establish physical display time. Separate state writes are a review risk. No concurrent race was reproduced.

**First tests.** Exercise failed submission, an old detach after replacement, the same size with a new surface, tilt, a transparent icon corner and a dropped textured stroke. Verify behavior in the normal profile with diagnostics disabled. Characterize marker and simple-path behavior before changing user interactions.

## Ownership by subsystem

### P2. Label placement and selection

[ConnectedNames](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/ConnectedNames.kt) (since moved to Mir), [MapVectorName](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/MapVectorName.kt) and [NameAtlas](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/NameAtlas.kt) span road joining, projection, history, collision, texture packing and a 96 ms fade. The 32 measurements and 12 accepted names are **label** budgets. Mir already supplies [shaping](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/VectorLabel.kt), [curved text](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/CurvedVectorName.kt) and POI placement. The host connects the collision decisions.

Move deterministic joining, placement history, obstacle testing and fade scheduling into a reusable Mir cartography component. Use one collision space with stable feature keys, external obstacles and explicit budgets. Preserve labels before icons, including through cross-level replacement. Keep language, categories, zoom thresholds, artwork choices and relative importance in Bmaps. Exercise ambiguous junctions, reversed tile completion, split parent/child roads, RTL shaping and a stationary camera after the fade ends.

[MapView](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/integration/MapView.kt) lines 145–164 scans and projects visible input again on the overflow path. Selected candidates need projection for layout too. [queryDisplayed](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorInspection.kt) builds a fresh `VectorPresentation` and calls `present` per visited fragment on tap. Measure projection counts, allocations and tap latency against a compact index tied to an accepted frame before adding a retained cache. Check the same overlap and clipping cases with CPU and indexed rendering.

### P2. Camera, overlays and terrain

| Current split | Proposed Mir responsibility | Bmaps responsibility and parity test |
| --- | --- | --- |
| [MirGesture](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/camera/MirGesture.kt) already uses Mir camera and fling math. [MirInteraction](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirInteraction.kt) and [MirGeometry](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirGeometry.kt) also transform and test geometry. | Share one forward/inverse transform and clipping contract with [PerspectiveView](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/PerspectiveView.kt). | Gesture enablement, immersive controls, navigation and lifecycle. Check gesture anchors, pitch, viewport replacement and world wrap. |
| [MapMarkerLayer](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/overlay/MapMarkerLayer.kt), [MapStroke](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/overlay/MapStroke.kt) and [MapPathTexture](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/overlay/MapPathTexture.kt) coexist with [MarkerLayerState](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MarkerLayerState.kt) and [SceneFrame](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/SceneFrame.kt). | Reuse indexing, clipping, draw ordering and hit testing where semantics agree. Compare identical scenes before replacing any path. | User object identity, selection actions, Compose content, location and accessibility. Check overlapping markers, current position, hit tolerance, tilted strokes and native/Compose order. |
| [BuildingSource](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/terrain/BuildingSource.kt), [BuildingShape](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/terrain/BuildingShape.kt), [CityGeometry](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/terrain/CityGeometry.kt) and [FieldTerrain](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/terrain/FieldTerrain.kt) prepare surfaces. Even normal tilted views use [GraphicsPreview](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/diagnostics/GraphicsPreview.kt). | Put generic ring handling, walls, clipping and mesh budgets alongside [SurfaceGeometry](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/SurfaceGeometry.kt) and [TerrainGrid](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TerrainGrid.kt). | Attribute interpretation, DEM access, colors, routes and focus. Separate production input from preview controls. Check holes, missing heights, shared edges, sloping ground, cancellation and parent replacement. |

City preparation on a worker warrants profiling under tile load. The source does not establish a second tile queue. Likewise, existing Mir picking and marker APIs need parity checks before substitution.

### P2. Source validation and cartography

[MapPackage.isDownloadedVector](../../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/model/MapPackage.kt) binds an application package profile to OpenFreeMap and `basic-v1`. Import and local package checks use [OfflineVectorStyle](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/OfflineVectorStyle.kt). Isolate the v1 compatibility predicate from visual style evolution and test existing packages before changing that coupling. Keep provider recognition, storage, credentials, download policy and attribute-to-category mappings in Bmaps.

The native [vector API](../../mir/native/src/vector/vector_api.cpp) and [offline scene](../../mir/native/src/vector/offline_scene.cpp) use the literal `name` for some labels. Retain the compatibility default. Prove an alternate field mapping with a second cartography consumer before expanding public API. A planar consumer must remain usable without XYZ addressing, geographic coordinates or POI categories.

### P2. Tile streaming

[TileSession](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/TileSession.kt), [MirTileFrames](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt) and [MirRenderer](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirRenderer.kt) already use shared [work capacity](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileWorkBudget.kt) and [presentation math](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TilePresentation.kt). Bmaps still owns coverage replacement, retained textures and accompanying feature state. The [stream](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileStream.kt) has an image-producing [painter](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileLayer.kt). An image alone cannot preserve labels, inspection and picking.

Keep a single live scheduler. For [TS6](MIR_TILE_STREAMING.md#delivery-and-exit-tests), replay recorded input independently through each implementation with identical camera, completions, cancellations and pressure. Compare requests per parent, visible coverage, opacity, retained metadata, selected feature, frame time, peak bytes and release on detach. Include transparent layers, offline overzoom, online replacement and two simultaneous maps. Switch only after parity. Keep application read failures and package lifecycle in the adapter.

## M79 verification blocker

Two [shared linkage checks](../../mir/verification/test_shared_bgfx_link.py) [including M21](../../mir/verification/test_shared_bgfx_m21_link.py) resolve paths above `mir/` to the Bmaps shared Gradle convention and, in one case, the root catalog. Six tests pass in the checkout. Four pass and two raise `FileNotFoundError` in an archive containing only Mir. Move Bmaps wiring assertions into the host suite and retain generic link checks in Mir. Run both suites in CI with the host files absent in the export job. Preserve provenance and fail on missing required inputs.

The [Vulkan comparison harness](../../mir/verification/compare_vulkan.py) lines 63, 71 and 82 also assumes `bes.max.bmaps` for layer, process and foreground detection. Pass the application identity from a host runner and verify a second package. This is a tooling dependency. The isolated renderer tests below passed using the workspace wrapper and cached toolchains. Independent bootstrap and mobile packaging remain unverified.

## Recommended sequence

1. **Instrument one failing view.** Count by parent and frame generation the eligible sources, absent or evicted metadata, candidates visited, collision and budget rejects, accepted pages and submitted draws. Record zoom, pitch and layer. Keep diagnostics opt-in and bounded. Reproduce the same pan across z16 on the saved map and an online vector source. Distinguish an empty source from a suppressed draw.
2. **Restore metadata** under the existing budget and queue. Write the eviction and cancellation regressions first. Measure recovery reads and memory alongside coverage.
3. **Fix admission and confirmation** in separate changes. Start with the cluster and texture probes, then move the accepted record out of Lab. Compare normal and Lab profiles. Preserve technical limits until measurements justify a change.
4. **Consolidate reusable algorithms** one at a time, starting with label placement, then transforms, overlays and surface geometry. Keep fixtures in the owning module. Add an import check preventing production rendering from depending on preview controls once that edge is gone.
5. **Run TS6 and M79 independently.** Host-specific test separation can proceed earlier. Require clean export verification and both mobile consumers before considering M80.

For visual and timing changes, freeze baseline captures on the same physical Honor at 0° and 55°, including fast zoom-out and a sustained pan. Compare frame-time tails, label stability, holes and selection. Check iOS simulator correctness separately. [BM-13](../KNOWN_ISSUES.md#bm-13) closed a measured startup regression. This review does not extend that result to motion or close Stage 7.3 acceptance.

## Evidence and limits

Opus High followed by Neon High independently reviewed selected excerpts. Both flagged production confirmation in Lab, split placement and silent admission loss. Neither reviewed the entire tree or this final report. Source checks found no demonstrated atlas strip mismatch, marker index offset defect or missing parent work charge. `NameAtlas.pack` preserves correspondence, marker entries are objects and `TileSession.vectorWork` budgets the parent decoder.

The following focused checks ran at the snapshot above. The archive used the checkout's Gradle launcher. The first Python command passed 15 tests. The paired discovery commands reproduce the export discrepancy. The two isolated Gradle invocations passed 39 core plus 6 Compose tests, then 27 JNI-backed tests. The Android host selection passed 157 tests.

```sh
python3 -B -m unittest scripts.test_map_engine_layout scripts.test_map_engine_packages scripts.test_mir_surface_session scripts.test_mir_boundary
a=$(mktemp -d)
git archive 1b6c20dc mir | tar -xf - -C "$a"
python3 -B -m unittest discover -s mir/verification -p 'test_shared_bgfx*py'
python3 -B -m unittest discover -s "$a/mir/verification" -p 'test_shared_bgfx*py'
./gradlew --offline --console=plain --max-workers=2 -p "$a/mir" -Pmir.mobile=false :mir-core:jvmTest --tests '*Poi*' --tests '*TileWorkBudget*' --tests '*TileStream*' --tests '*Perspective*' --tests '*TextureSlotCache*' :mir-compose:jvmTest --tests '*VectorLabel*' --tests '*CurvedVectorName*'
cmake -S "$a/mir" -B "$a/jni" -G Ninja -DMIR_HOST_JNI=ON -DCMAKE_BUILD_TYPE=Release
cmake --build "$a/jni" --target mir_core -j 3
./gradlew --offline --console=plain --max-workers=2 -p "$a/mir" -Pmir.mobile=false -Pmir.jniHostDir="$a/jni" :mir-core:jvmTest --tests '*TileStream*' --tests '*VectorName*' --tests '*VectorPresentation*'
./gradlew --offline --console=plain --max-workers=2 -Pmir.lab=true :core:map-engine:testAndroidHostTest --tests '*Poi*' --tests '*MapVectorName*' --tests '*VectorLabState*' --tests '*MirFlash*' --tests '*MirTileFrames*' --tests '*SurfacePicking*' --tests '*MirInteraction*' --tests '*TileSession*' --tests '*MirLayerParity*' --tests '*Inspection*' --tests '*Building*' --tests '*MapMarkerLayer*'
```

Three temporary host probes injected through a local Gradle init script characterized the admission cases in the table. They are outside the repository and the counts above. Their observed losses are not acceptance criteria. No device, simulator or full-suite run was part of this audit.
