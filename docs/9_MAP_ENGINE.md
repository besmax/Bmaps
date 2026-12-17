# Coordinates and Raster Renderer

Phase 3B implements Web Mercator math, a renderer-independent raster API, the MapComposeMP adapter, and a deterministic offline sample in the constructor. Phase 3C now supplies the online constructor, credential entry, and provider selection as described in document 8; the deterministic sample remains a debug/test fixture.

## Coordinates and coverage

`WebMercator` implements the existing `CoordinateTransformer` for EPSG:4326 and EPSG:3857 inside the square tile world's coverage. Longitude is -180 through +180 degrees; latitude is ±85.0511287798066 degrees. Unsupported CRS, non-finite coordinates, and positions outside coverage fail explicitly. The Phase 9 display transformer additionally uses bundled PROJ data for geographic 2D EPSG:4326, EPSG:4284 and EPSG:9475.

`normalized`, `geographic`, `tileAt`, and `tileBounds` convert between geographic coordinates, the unit square, and canonical top-origin XYZ tiles. At +180 longitude and the southern edge, point lookup chooses the last tile; -180 chooses the first. Internal edges use floor ownership. These endpoint rules do not silently clamp unsupported coordinates.

`splitBounds` splits an antimeridian-crossing selection into west-to-180 and -180-to-east rectangles without sorting away the crossing. Zero-area or out-of-coverage bounds fail. Rendering does not automatically repeat the world or join crossing regions; callers explicitly handle the split.

Floating-point geographic/tile conversions support levels 0–52; higher levels return null because Double cannot reliably distinguish every tile boundary. Integer tile addressing supports levels 0–63. These are numeric representation limits, not an application zoom-18 cap. [OSM's coordinate formulas and Hachiko example](https://wiki.openstreetmap.org/wiki/Slippy_map_tilenames) supply independent fixtures.

## Raster API and engine limits

Public configuration and events contain no MapComposeMP types:

- `TilePyramid`: inclusive source levels, Long origin column/row, rectangle dimensions in tiles at the lowest source level, and square tile size.
- `MapViewport`: normalized center within that rectangle and scale relative to its fit-to-container scale.
- `RasterMapConfig`: initial viewport, display scale limits, and pan/zoom enablement. Rotation is disabled for this adapter.
- `RasterLayer`: stable ID, opacity, and a suspending factory opening a fresh, independently owned source. Layers share the configured tile matrix and coverage; sources must supply matching PNG/JPEG dimensions. Visibility and opacity apply independently to every user layer, including the root. Hidden and zero-opacity layers do not open sources. The adapter supplies a transparent PNG backing layer because MapComposeMP requires a decodable bottom tile and ignores that layer’s opacity; this backing image is not a package asset.
- `MapEvent`: viewport/tap observations, typed tile failures, and initialization/configuration failures. `positionOf` and `coordinateAt` convert regional interaction positions to/from geographic coordinates within the floating-point precision range.

WorldTileCoverage validates absolute XYZ rows and columns over the full requested integer level range. Only the legacy world window chooses a reduced level span and moves a local origin.

MapComposeMP 1.1.3 takes Int pixel dimensions, numbers its local pyramid from zero, and uses scale 1.0 at its highest level. TilePyramid.sourceKey accepts nonnegative Int or Long offsets and checks parent coverage before converting to absolute XYZ addresses. Full level 63 fits without materializing a signed tile count. Geographic conversion remains limited to level 52. The adapter maps local indices to absolute source levels and Long tile origins. `engineSize()` rejects dimension overflow; source levels are never silently removed. Scale values that would overflow scaled viewport pixel coordinates are also rejected. A null maximum display scale selects the engine's normal overzoom allowance, bounded by its integer coordinate range.

For example, a full world with 256-pixel tiles supports source levels 0–22 in one engine instance. Higher source levels are supported through smaller tile-aligned regional windows, including integer-addressed windows reaching level 63. A whole-world 0–23 pyramid cannot fit this engine instance and requires regional windows. The online constructor selects a window for the current viewport and replaces the session when the pyramid changes. At minimum source level 1, a full world needs `columns = 2` and `rows = 2`; the default one-by-one window covers one tile at the minimum level.

`OnlineMapViewModel` and the fixture ViewModel own a `RasterMapRenderer`. The renderer owns MapState, source sessions, retained viewport, zoom controls, and a bounded Channel exposed as a generation-tagged event Flow. MapComposeMP types remain internal to the core adapter. `RasterMap` only observes renderer state, reports layout size, and renders MapUI. The owning ViewModel runs the renderer in `viewModelScope`; backgrounding or removing the composable does not shut down MapState or discard its decoded tiles. Clearing the navigation entry's ViewModel cancels the runner and releases the engine and sources. This is in-memory retention, not restoration after process death.

Content or nonzero layout-size changes cancel and join the previous session before opening its replacement. Transient zero-size layout reports are ignored. A runner mutex prevents multiple concurrent owners. The renderer retains its viewport across layout changes for the same content; changing content supplies a new initial viewport. Returning from the background with the same content and dimensions reuses the existing engine and decoded tiles. The feature ViewModel consumes renderer events and rejects retired generations. Initialization and cleanup failures use `MapUnavailableReason`; feature presentation maps failures to string resources.

The configured worker count is 8, matched by the default provider concurrency and native per-host request/connection limits. Provider-specific concurrency and request pacing still apply independently; the default request-start interval is zero. The generic transport retains its global limit of 16.

## Experimental Mir renderer

For a local comparison build enable all three flags together with the [prepared graphics dependencies](../mir/GRAPHICS.md#offline-shaders).

```sh
./gradlew -Pmir.mobile=true -Pmir.samples=true -Pmir.renderer=true :androidApp:assembleDebug
python3 -B scripts/check_mir_apk.py androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

The APK check resolves Bmaps and Mir type references against class definitions across all DEX files and checks JNI names for four ABIs. It does not execute the linker. After switching renderers verify the actual APK before installation. If definitions are missing, rebuild the map-engine and app outputs from clean intermediates and repeat the check.

Omit the flags for the standard MapComposeMP build and pass `--expect legacy` to the checker. Comparison builds omit non-debug Android app variants and the release Shared framework. Pass `requestMir = false` to `RasterMapRenderer` to compare against MapComposeMP in the same debug build. Mir owns the Android SurfaceView and iOS Metal layer only during attachment. The renderer retains the logical viewport across size changes and rejects camera commands from a retired session. Coordinates use normalized pyramid space and physical viewport pixels. Dragging constrains each moving axis to the larger of the map and viewport extents. Pinching recomputes these bounds at the destination scale. An untouched axis retains its programmatic center. Android recovery chooses Vulkan or GLES. The platform adapters submit ordered premultiplied RGBA quads with a maximum of 64 texture slots and 8 MiB uploaded per submission. The slot cache keeps neighboring images with a 32 MiB retention target and reuses the largest unused textures under pressure. Mobile swap-chain resize preserves sampled textures. Context loss invalidates all slots. The online constructor keeps its original source factory, credential boundary and network policy. A Mir session opens only visible layers and drains all outstanding reads on retirement. Planning uses Long offsets and prefers the closest available level that fits 48 tiles and 6 MiB, reserving capacity for geometry. The decoded cache retains at most 96 tiles and 12 MiB. A single visible layer can refine fully visible tiles one level after 120 ms of camera rest. Four child tiles form a 2×2 texture. The page cache retains up to 16 MiB plus bounded parent previews. Pages larger than 6 MiB and missing child groups use the preview. Clipped parents retain cached pages but do not initiate new refinement reads. Rendering replaces each parent in place over successive submissions, preserving opacity. The shader clamps filtering at each internal tile boundary. A theme-colored quad covers the space outside the map.

Mir reprojects the displayed grid from its source camera on each gesture update. Zoom buttons interpolate log scale over 240 ms on the Compose frame clock. A further tap adjusts the pending destination and a gesture interrupts it. Level selection uses a 0.125-level margin and reserves one eighth of the tile limit on promotion to reduce oscillation. During replacement, opaque raster tiles already on the GPU can cover incoming tiles until their reads settle, then fade out over 120 ms beneath geometry. Translucent content switches without stacking alpha. A cold cache or exhausted slot or draw capacity skips the extra pass. No outgoing image is uploaded for the fade.

The initial adapter can display a blank frame if even the coarsest level exceeds those limits. A camera change keeps outstanding reads for visible addresses and cancels displaced ones. Completed images enter the cache immediately. A missing tile stays suppressed while visible. After a read or decode failure a viewport change can arm one retry with delays of 250, 500 and 1000 ms, up to three retries per continuously visible address. Leaving the plan resets the limit. During zoom the adapter can retain the complete previous frame while it covers at least as much area as the pending replacement. It chooses one frame to avoid doubling translucent layers. Continued panning limits the wait for partial images to 500 ms. During transitions a waiting surface retries after the previous renderer stops. Paths and explicitly GPU-backed pins share the raster submission. The adapter reserves space for GPU pins before drawing paths and uses the emitted geometry for picking. It can still truncate complex paths at 10,000 quads. GPU pins use a tinted 16-pixel disc and circular hit testing. Other markers and callouts remain in Compose. Compose markers receive taps before the GPU layer. Surface identity follows renderer and content generation across viewport resizes. A failed view retries on the next session. Presentation timing, synchronized selection and on-device parity require separate verification.

## Ownership and failure handling

`RasterTileSession` owns opened sources and active read jobs. Partial initialization closes already-opened sources. Disposal shuts down MapState, cancels and joins reads, and closes all sources once, including when cleanup of another source fails. Suspending cancellation remains cancellation.

MapComposeMP 1.1.3's `shutdown()` cancels jobs and immediately closes its tile dispatcher, which caused an iOS `Dispatcher TileCanvasThread was closed` crash during initial layout changes. The adapter cancels and joins the engine scope before calling `shutdown()`, under `NonCancellable`, and closes tile sources in `finally`. This narrowly scoped compatibility workaround accesses the pinned engine's internal scope with visibility suppressions; review it when changing MapComposeMP versions.

Each returned RawSource contains complete in-memory tile bytes. It owns no socket/file handle; MapComposeMP closes it after decoding. PNG/JPEG signature, encoded size (2,000,000 bytes), and exact tile dimensions are checked before decode. Android reads dimensions with BitmapFactory bounds-only decoding; iOS reads dimensions through Skia Codec. This avoids allocating and decoding a validation bitmap before MapComposeMP decodes the image for display. Missing tiles return null; failed requests and rejected signatures, sizes, or dimensions emit `TileFailed` first. Header validation does not prove pixel data is intact. Decode failures after valid headers are handled by MapComposeMP as an absent bitmap and do not currently produce a separate feature error event. The internal event channel is bounded and nonblocking; it is not durable event delivery.

The sample alternates generated PNG/JPEG tiles and makes no HTTP requests. Its ViewModel reports persistent sample errors as state. Global DI contributions are public so the umbrella can discover them. iOS debug builds accept `--preview-map` to open the constructor for repeatable simulator smoke checks; release builds ignore it.

## Renderer reference

The MapComposeMP 1.1.3 adapter uses `MapState`, `addLayer`, `Forced`, `onTap`, `setStateChangeListener` and `shutdown`.

## Phase 8 vector overlays

`RasterMap` accepts renderer-independent `MapMarker` and `MapPath` values plus composable marker content and a selection callback carrying the local map position. It attaches overlays to the active engine using a composition effect and removes them when their IDs disappear or the engine changes. Existing markers retain their native registration and composable identity: position, stacking order, and anchor updates use `moveMarker`, `updateMarkerZ`, and `updateMarkerOffset`; content reads the latest value by ID. This preserves local animations when object properties or selection change. Changed paths are replaced. Paths support strokes and translucent polygon fills; markers use the viewer's tintable SVG catalog. Geographic annotation models, edit history, visibility, and validation stay in the viewer/domain layers. MapComposeMP remains encapsulated.

The renderer also exposes a latest `MapCameraSnapshot` flow containing the active pyramid, fit-relative viewport, measured layout, fit scale, effective maximum scale, and visible window. Consumers use this for screen-distance calculations without depending on MapComposeMP types. Camera snapshots are cleared when an engine session is retired.

`RasterMapCallout` attaches composable content with MapComposeMP 1.1.3's `addCallout`, updates its coordinate with `moveCallout`, and calls `removeCallout` when the attachment leaves composition. MapComposeMP types remain private to the adapter. The feature controls local screen offsets and visibility animations. Native `autoDismiss` is disabled so removal can wait for the exit animation; the viewer's `autoDismiss` flag controls logical dismissal on map gestures. Card touch bounds are retained only while attached and excluded from the map's gesture-start/long-press observer, so callout controls and content scrolling stay interactive. Multiple attachments with distinct IDs are supported by the core API.

`RasterMap` observes gesture starts on the initial pointer down outside callout cards without consuming map input. Its long-press observer waits for further pointer events only while pointers remain pressed; an already observed release completes that gesture instead of absorbing the next one. This lets the viewer dismiss a selected-object callout as soon as a following pan starts.

## Phase 9 PROJ integration — 2026-09-29

The selectable geographic systems are WGS 84 (EPSG:4326), SK-42 / Pulkovo 1942 (EPSG:4284) and PZ-90.11 (EPSG:9475). Their geographic 2D definitions are present in [PROJ's EPSG-derived database](https://github.com/OSGeo/PROJ/blob/master/data/sql/geodetic_crs.sql). SK-91 is superseded. EPSG:4284 is not a zoned Gauss–Krüger projected CRS. Web Mercator remains the renderer's projection and existing compatibility path, while these three systems define the new display selector.

The source implementation uses PROJ's C API behind a session-based adapter, via Android JNI and iOS cinterop. Native handles stay private, calls are serialized per session, operations are reused, and sessions release contexts and operations on close. The native module uses convention plugins and catalog-pinned source archives; only `:shared` generates an iOS framework. PROJ's SQLite symbols are isolated from other SQLite users with a separately compiled, renamed SQLite amalgamation.

The matching `proj.db` is embedded in the native library resources. Runtime networking is disabled. Candidate operations that require grids are excluded, so the currently supported offline subset needs no separately bundled grids. PROJ documents its [resource requirements](https://proj.org/en/stable/resource_files.html) and [cross-compilation setup](https://proj.org/en/stable/install.html).

Use full EPSG CRS identities rather than ellipsoid-only PROJ strings. The adapter normalizes axis order with `proj_normalize_for_visualization` so application x/y stays longitude/latitude in degrees. It selects the most accurate candidate whose area contains the point, prohibits ballpark operations, requires a documented nonnegative accuracy, and excludes operations requiring unavailable grids. It returns explicit missing-operation/out-of-area errors rather than substituting identity. These controls are specified in the [PROJ C API](https://proj.org/en/stable/development/reference/functions.html).

The public display scope is 2D. For a time-dependent operation requiring coordinate time, the adapter supplies the PZ-90.11 reference epoch 2010.0 and retains it in operation metadata; the compact viewer widget omits epoch labels. DEM heights remain orthometric values in the dataset's own vertical reference, not ellipsoidal inputs to a horizontal conversion. Do not infer survey-grade accuracy from angular display precision.

The source implementation also adds a Preferences selector for the three geographic systems and transforms the WGS 84 map center before formatting the viewer readout. Format selection applies to all three. A legacy EPSG:3857 preference remains supported.

## Device-position overlays

`currentLocationOverlays` accepts renderer-independent geographic coordinates, horizontal accuracy, and the active pyramid. It renders a centered blue location marker and a noninteractive geodesic accuracy polygon clipped to the tile rectangle. Dateline longitudes are unwrapped around the fix before clipping. Location sensor ownership stays in `core:location`; the renderer has no dependency on that module. `MapPath.clickable` defaults to true for existing annotation behavior. `scaleAtZoom` converts an absolute source level to fit-relative camera scale and clamps to renderer limits. See `20_CURRENT_LOCATION.md`.

Coordinate-session cancellation checks run after mutex acquisition and before/after the synchronous native transform. A cancelled call cannot publish a result or begin another transform after waiting for the lock. An executing native call is allowed to finish safely; session close remains serialized. The viewer separately conflates pending center/preference inputs, waits 120 ms before lookup, and guards publication by lookup version; see `17_ELEVATION_READER.md`.

## Activity vectors and camera

Viewer-owned TrackMapLayer supplies separate planned, recorded-return, preview, selected-edge and recorded strokes through MapPath. Geographic segments remain independent; clipping retains edges crossing the regional rectangle. Date-line crossings and unsupported Web Mercator coordinates split display. Clickable package-route previews reopen their selection card; all route pages for the open map can be rendered independently of list paging. Display budgets never replace stored/navigation geometry.

The core adapter reports pan beyond touch slop separately from initial touch/callout dismissal. Viewer presentation controls free-area following, cancellable camera movement and explicit Return to position, within package coverage. A tap/zoom button does not permanently disable following. The location marker supports the viewer's navigator-arrow presentation without moving recording policy into the renderer. Detailed camera/arrow behavior belongs to [document 22, section 8.10](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui).

## Package-free activity viewer

RasterMapRenderer.setContent accepts zero raster layers. Its map/camera/vector session uses a neutral themed background without a tile-source factory or simulated raster results. The package-free viewer supplies a global level-0–18 Web Mercator pyramid. Activity details can fall back to this map or explicitly fit the full path without raster coverage constraints. Selectable recorded strokes retain source sample IDs and share measured-time selection with charts; Web Mercator/date-line clipping limits remain explicit. Initial geometry fit is presentation-owned and does not restart sensors.

Activity UI/display limits belong to [document 22](22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing); its [status section](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence) records test results and interface limits.
