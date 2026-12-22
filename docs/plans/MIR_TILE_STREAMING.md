# Mir streaming tiles

Design proposal against `29d40b93`. These declarations are sketches for discussion. See the [Mir API status](../../mir/README.md#streaming-tiles) for implemented contracts. See the [boundary audit](NATIVE_MAP_RENDERER.md#bm-13-architecture-audit) and [current host responsibilities](../../mir/GUIDE.md#raster).

## Decision

Give one viewport one `TileStream`. The caller supplies ordered layers, a camera and a frame clock. Mir requests canonical source tiles, prepares images off the owner thread and returns a bounded [GraphicsFrame](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/GraphicsFrame.kt). A small image, a scanned drawing and a saved vector map use the same scheduling and fallback rules. Moving the camera never requires rebuilding the layer list.

Keep [RasterLayer](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/LayerNode.kt) for a collection of already decoded scene tiles. Adding asynchronous reads to the sealed scene hierarchy would give a synchronous scene snapshot a second lifetime. The first implementation targets textured quads on an existing graphics surface. Compose hosts can continue to use [MirSurfaceMap](../../mir/GUIDE.md#overlays-on-a-native-surface). A Canvas adapter, indexed geometry, feature queries and persistent preview storage are separate extensions.

| Owner | Responsibility |
| --- | --- |
| Application | Choose the initial pose, supply readers, style and limits, decide permission, storage, retry and purge policy. Close borrowed resources after retirement. |
| Mir Kotlin API | Validate and snapshot inputs, bridge suspending reads and bounded preparation jobs, expose frame demand and immutable results. |
| Mir native plane | Select demand and disjoint fallback regions, prioritize work and reject stale results. Carry split coordinates through clipping. |
| Mir cartography and codecs | Map geographic coordinates to the plane, translate addresses, decode supported formats and evaluate supplied styles. |
| Surface presenter | Own the graphics context, combine overlays, stage once, submit and report the outcome. Keep physical presentation evidence separate. |

## Public API levels

The agreed direction is one rendering pipeline with three entry points. Names for the upper levels remain provisional. A higher level owns its lower-level instance or borrows an existing one under an explicit lifetime contract. Never create a second camera authority, cache, demand queue or frame loop for the same view.

| Entry point | Who owns the state | Intended use |
| --- | --- | --- |
| Declarative Compose | A remembered state owns the renderer unless the host supplies one. Dispose only owned resources. | A general plane view and a map convenience wrapper. Evolve [MirMap](../../mir/GUIDE.md#compose) compatibly. A Kotlin DSL declares stable layer IDs and order. Recomposition diffs those IDs and preserves readers. |
| Managed renderer | The application owns the logical renderer across surface changes. | Default Bmaps integration. Apply atomic layer transactions, camera commands and quality profiles. Observe events and selected state without recomposing the whole screen on every frame. |
| Streaming and graphics | The presenter controls frame acquisition, submission and retirement. | Custom surfaces and diagnostics. Use the [stream contract](#kotlin-contract) and the existing graphics API. Never acquire concurrently with a managed presenter. |

Keep plane rendering available without Compose, DI, HTTP or SQLite. Optional source adapters may supply network or file access. A map wrapper supplies projection and addressing. A source factory binds an immutable grid, content profile, reader, painter and costs. Built-in raster and vector factories select compatible codecs. A custom factory accepts explicit implementations. Profile names and memory defaults need measurements before publication.

## Raster and vector selection

Use the same layer operations for both kinds. Select content by the source descriptor. The low-level reader returns bytes because its layer already binds the decoder. Validate each payload against the allowed formats and dimensions. A mixed PNG/JPEG raster source may choose a decoder per payload. Reject undeclared formats and malformed data without probing unrelated decoders or changing the source kind.

| Decision | Raster | Vector |
| --- | --- | --- |
| Source level | Compare actual texel density with display density. Prefer native detail when it fits. | Choose available source geometry using the profile. A finer display target may reuse geometry within declared limits. |
| Smaller target | Decode or filter the same footprint, preserving alpha, borders and the actual edge size. | Paint the same footprint at the requested size with scale-aware strokes and a validated quality fallback. |
| Beyond the finest level | Magnify the last available pixels. Never request fictitious children or claim new detail. | A cartography extension can rasterize a crop of a real parent. It must specify that crop and key it separately. |
| Picking | Return the plane position for a tap. Pixel sampling or external feature data needs a separate capability. | Feature queries need a confirmed presentation and retained feature identity. A baked texture alone provides neither. |

For automatic selection, compute `r = viewport.camera.pixelsPerUnit * level.unitsPerPixel` per layer. Rank by ascending `abs(log2(r))` with a finer tie break. For example, a 512 px tile displayed across 256 physical pixels has the same density mismatch as a 256 px tile displayed across 128 pixels. The encoded file size and level number do not determine resolution. Keep the current level within a hysteresis band. Traverse only declared levels. A forced source level restricts the layer to that ID, rejects unknown IDs and disables child refinement. Permit downsampling the forced level within the same footprint.

Admit the visible layers together under shared limits, reserving coverage before spending spare bytes on detail. Retain independent level choices for layers in the same world plane. Different grids require explicit mappings. Coarsen only where needed and preserve compatible resident coverage. Report `limited` if no supported combination fits. This is a proposed capability. Bmaps still validates [aligned package layers](../14_RASTER_LAYER_COMPOSITION.md#constructor-and-alignment) and [plans them together](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt). Keep that policy available during migration.

Before switching Bmaps, test 256 and 512 px sources covering the same world area, different level IDs, a missing intermediate level, forced selection, zoom oscillation, mixed PNG/JPEG, transparent overlays and a raster base under vector content. Check exact requested addresses, UVs and layer order at a shared boundary. Verify that changing a vector palette preserves raster image identity and does not reread unaffected tiles. The first implementation covers texture-backed layers. Indexed rendering, labels and picking retain their existing paths until separately proven.

## Kotlin contract

Proposed package `bes.max.mir.tiles` in `mir-core`. The sketches omit KDoc and factory bodies. Reuse [MirResult](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MirResult.kt), `LayerId`, `ScenePoint`, `SceneBounds`, `SceneViewport` and the existing graphics types.

```kotlin
data class TileAddress(val level: Int, val column: Long, val row: Long)

data class TileLevel(
    val id: Int,
    val widthPx: Long, val heightPx: Long,
    val tileWidth: Int, val tileHeight: Int,
    val unitsPerPixel: Double,
    val origin: ScenePoint = ScenePoint(0.0, 0.0),
    val firstColumn: Long = 0, val firstRow: Long = 0,
)

fun interface TileReader {
    suspend fun read(address: TileAddress, maxBytes: Long): MirResult<ByteArray>
}

data class TileTarget(
    val address: TileAddress,
    val sourceWidth: Int, val sourceHeight: Int,
    val outputWidth: Int, val outputHeight: Int,
    val maxScratchBytes: Long,
)

fun interface TilePainter {
    suspend fun paint(target: TileTarget, bytes: ByteArray): MirResult<TextureImage>
}

data class TileCost(
    val maxReadBytes: Long,
    val readScratchBytes: Long,
    val paintScratchBytes: Long,
)

data class TileLayer(
    val id: LayerId,
    val sourceId: String,
    val sourceRevision: Long,
    val levels: List<TileLevel>,
    val coverage: List<SceneBounds>,
    val reader: TileReader,
    val painter: TilePainter,
    val paintRevision: Long,
    val cost: TileCost,
)

data class TilePlacement(
    val id: LayerId,
    val opacity: Float = 1f,
    val forcedLevel: Int? = null,
)
```

**Grid.** Levels are ordered coarse to fine by strictly decreasing positive finite world units per source pixel. IDs are unique in 0..63 and increasing, with gaps allowed. The ID is an address component. Scale comes from geometry. Use axis-aligned grids with square source pixels, rectangular tiles and a downward y-axis. The first tile begins at the level origin. For column `c`, compute `x = (c - firstColumn) * tileWidth`, then use `min(tileWidth, widthPx - x)` for the actual width. Apply the same rule to rows. Validate all products, offsets, positive dimensions and last addresses with checked arithmetic before scheduling.

Coverage is an explicit union of half-open world rectangles. Intersect each level with it. An empty list produces zero requests. Count overlapping rectangles once. Clip at the real content edge and adjust UVs before rotating. Intersect ready footprints in world space even for a 3:1 ratio or different origins. Never infer parentage from consecutive IDs. Choose detail using physical pixels per unit, with hysteresis and a finer tie break. Reject non-representable geometry instead of silently rounding adjacent edges together. The initial Kotlin input uses a local origin near the data. Keep large absolute tile indices in Long and subtract before floating-point conversion. Full split-plane camera input, repeated worlds and non-axis-aligned grids need separate coverage tests before migration.

**Read once, paint at the requested size.** The reader sees a canonical address and returns immutable bytes. The painter receives the actual edge size and the requested output size over the same footprint. Neither operation receives the display camera. The same read can feed a preview and a final texture. The painter may decode at full size and filter internally, or render directly to target size. Produce continuous premultiplied RGBA8 of the exact output dimensions with `quadrantAtlas = false`. Never mutate returned arrays. Validate size, byte count and format limits before admission. Charge scratch memory separately. A codec unable to meet the target reports a failed preparation. Do not silently substitute a wrong-sized texture.

**Allocation contract.** `TileCost` declares a positive maximum payload per read and nonnegative scratch limits per active operation. Before dispatch reserve the full read bound against encoded capacity or the checked product of output width, height and four against decoded capacity. Reserve scratch against working capacity in both cases. Transfer actual bytes from reservation to cache on completion and release unused capacity on every exit. Pinned inputs remain charged. Include decode expansion, native copies and filtered page assembly in the working limit. The stream owns preview chains. The first painter contract returns one plain image with no nested preview or indexed buffer. A custom codec must enforce its own bounds before allocating. Mir can reject excess output but cannot sandbox arbitrary callback allocations. If a single operation cannot fit, report a limit without repeatedly dispatching it.

Ship a Mir painter for premultiplied RGBA8 with filtered reduction. A cartographic factory can later configure MVT painting with [VectorFeatureStyle](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/VectorFeatureStyle.kt), field mappings and source limits. A custom painter keeps new formats outside the scheduler. Overzoom crops require an explicit source subrectangle in a later extension. A smaller output size never changes the source footprint.

**Failures.** Only a reader's `MirError.Missing` marks an absent address. Suppress further reads during continuous demand for that revision. Other errors leave a failed region and keep healthy neighbors. A painter failure never marks the source missing. Cancellation propagates and never consumes retry allowance. Map ordinary source exceptions to `SourceFailure`, retain detailed transport errors in the host and never include credentials in a cache key. Reuse [MirByteSource](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MirByteSource.kt) through a caller-supplied address-to-key adapter where appropriate.

## Owner and frame loop

```kotlin
data class TileLimits(
    val maxReads: Int, val maxPainters: Int,
    val maxQueued: Int, val maxPlanWork: Int,
    val maxDraws: Int, val maxImages: Int, val maxUploadBytes: Long,
    val maxVisibleBytes: Long,
    val maxEncodedBytes: Long, val maxDecodedBytes: Long,
    val maxWorkingBytes: Long,
)

enum class TileSubmission { Submitted, Dropped, ContextLost }

interface TileFrame {
    val sequence: Long
    val surfaceGeneration: Long
    val animating: Boolean
    val viewport: SceneViewport
    val graphics: GraphicsFrame
    val pending: Boolean
    val missing: Int
    val failed: Int
    val limited: Boolean
}

interface TileStream {
    suspend fun replace(layers: List<TileLayer>): MirResult<Unit>
    fun compose(order: List<TilePlacement>): MirResult<Unit>
    fun update(viewport: SceneViewport, surfaceGeneration: Long): MirResult<Unit>
    fun retryFailed(layer: LayerId): MirResult<Unit>
    fun acquire(nowNanos: Long): MirResult<TileFrame>
    fun finish(frame: TileFrame, result: TileSubmission): MirResult<Unit>
    suspend fun suspendSurface(surfaceGeneration: Long): MirResult<Unit>
    suspend fun close(): MirResult<Unit>
}
```

Proposed factory `openTileStream(owner: CoroutineScope, limits: TileLimits, requestFrame: (surfaceGeneration: Long) -> Unit): MirResult<TileStream>`. Require the creating thread and a confined dispatcher. Use a supervised child of the host scope. One owner serializes all public operations. Use [MirSession](../../mir/README.md#kotlin-session-api) conventions for wrong thread, invalid arguments, busy and closed results. A stream accepts immutable viewport snapshots and never issues camera commands, takes a native window or registers the same reader a second time via `MirSession.setLayer`.

1. **Register.** Open detached. Validate positive limits and snapshot back-to-front layers in `replace`. Reject duplicate or blank IDs, invalid coverage, invalid levels and inconsistent revisions atomically. An empty list removes all layers. Preserve opacity for retained IDs. New layers start opaque. Synchronous `compose` accepts exactly one placement per current ID in back-to-front order with finite opacity in 0..1. It never replaces readers or painters. Crossing zero or changing a forced level changes visible demand. A null forced level restores automatic selection. Reject invalid placements as a batch.
2. **Attach and update.** Pass a positive host generation on the first valid `update`. Reuse it for camera motion. Suspend before changing generation. Every surface replacement, even at identical size, needs a greater generation. Reject old tokens. Preserve still-visible work and reproject ready placements immediately.
3. **Wake.** Mir invokes the nonthrowing `requestFrame` callback on the owner once per dirty interval. The callback posts a display tick tagged with the current generation and must not reenter the stream. Discard delayed ticks for an old generation before acquiring. Acquire clears the pending wakeup. Completions during a borrow retain a dirty bit through finish. While attached, schedule the next tick for an active fade or changed content. Waiting for IO alone never polls the display clock.
4. **Borrow.** Call `acquire` with nonnegative monotonic nanoseconds and submit synchronously on the owner. Hold at most one frame. Always finish that exact object once in `finally`. Reject foreign, retired or duplicate frames without disturbing a live borrow. Check stream, generation and sequence. A borrow ends at finish. Presenter resources retained across frames need their own budget. Never retain a borrowed frame for picking.
5. **Submit.** Combine overlays at the frame viewport, then call [TextureSlotCache.stage](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TextureSlotCache.kt) once. Pass the staged frame to `render`. Report Submitted on success. If `canAdvance` is true the presenter requests another tick even if no IO remains. A dropped frame waits for host retry or a new invalidation. Retain the last confirmed presentation for picking. A successful submission is not evidence of physical display.
6. **Detach.** Finish any borrow first. `finish(frame, ContextLost)` immediately revokes the generation and stops ticks. The presenter resets lost slots and awaits `suspendSurface` before reattachment. Ordinary detach calls the same suspending operation directly. Pass the retiring generation in both cases. A stale detach cannot suspend its successor. Cancel and drain active work, retain bounded reusable CPU data and reattach with a new generation. Reject publication from the old surface.
7. **Retire.** Return `Busy` for conflicting operations during a borrow or a suspending drain, except for joining shutdown. A close requested inside a synchronous borrow returns `Busy` and the caller must retry after finish. Scope cancellation marks closing and lets the non-suspending submit block release its frame in `finally`. Once a replacement commits on the owner, drain retired registrations in a non-cancellable section even if the caller is cancelled. Close takes precedence over an active drain, joins it, then drains the rest. Repeated close joins the same teardown. Keep the owner dispatcher alive until cleanup completes. Only the host closes readers, after retirement and release by all borrowers. If a replacement caller loses its result to cancellation, await close before disposing either set of readers.

`pending` covers scheduled visible work, excluding animation and speculative reads. `missing` and `failed` count distinct visible source addresses for the selected plan, including failed members of partially available pages. `limited` means the planner could not admit the entire requested coverage even at the coarsest supported representation. All four fields describe preparation. A settled frame may still contain holes. Stop waking the presenter when a terminal limit is reached. Report `limited` independently of missing or failed input and reconsider on changed demand or limits. Retrying explicitly re-arms only failed visible work once. There is no automatic retry loop.

## Two consumers

These call sites use the proposed API. The caller supplies file access or an existing package reader. The presenter stays the same.

### Image inspection

A 1000 × 777 image has a coarse 334 × 259 representation. The last coarse column extends to world x = 1002, so the common footprint clips it at 1000. Fine tile (3, 6) has 232 × 9 source pixels. The two IDs differ by seven and the scale ratio is three.

```kotlin
fun drawing(reader: TileReader, rgba: TilePainter) = TileLayer(
    id = LayerId("drawing"),
    sourceId = "scan-17",
    sourceRevision = 1L,
    levels = listOf(
        TileLevel(2, 334, 259, 256, 128, 3.0),
        TileLevel(9, 1000, 777, 256, 128, 1.0),
    ),
    coverage = listOf(SceneBounds(0.0, 0.0, 1000.0, 777.0)),
    reader = reader,
    painter = rgba,
    paintRevision = 1L,
    cost = TileCost(256L * 128 * 4, 0L, 256L * 128 * 4),
)

val inspectionView = SceneViewport(Camera(500.0, 388.5, 1.0, 0.0), 800, 600)
```

### Saved vector area

The host converts the source matrix and geographic pose once. This synthetic area starts at absolute column 4771 and row 2366. Each base tile spans one world unit. Its finer grid spans the same area. Source addresses stay absolute. A saved footprint may cut through the outer tiles. The host resolves the profile offline and passes a configured painter. No provider identifier enters the planner.

```kotlin
fun savedArea(reader: TileReader, styledMvt: TilePainter, bounds: TileCost) = TileLayer(
    id = LayerId("base"),
    sourceId = "package-42/base",
    sourceRevision = 7L,
    levels = listOf(
        TileLevel(13, 33L * 512, 34L * 512, 512, 512, 1.0 / 512,
            firstColumn = 4771, firstRow = 2366),
        TileLevel(14, 66L * 512, 68L * 512, 512, 512, 1.0 / 1024,
            firstColumn = 9542, firstRow = 4732),
    ),
    coverage = listOf(SceneBounds(0.0, 0.5, 32.5, 34.0)),
    reader = reader,
    painter = styledMvt,
    paintRevision = 3L,
    cost = bounds,
)

val areaView = SceneViewport(Camera(16.25, 17.25, 32.0, 0.0), 1080, 2376)
```

For a palette change, replace the layer with `base.copy(painter = night, paintRevision = 4L)`. Keep valid source bytes and geometry. Rebuild style-dependent outputs. Geometry reuse depends on the painter retaining a bounded, revision-aware cache. The byte contract alone cannot guarantee a single decode. Use `compose` for ordering or opacity changes, preserving ready images and active reads for layers that stay visible. A reader or transport change requires replacement even if the bytes are identical. Treat a changed reader instance as a new registration. Keep reader instances stable across style changes. Components run concurrently up to the configured limits. Dispatch blocking IO away from the owner, run painters on a bounded worker dispatcher and propagate cancellation. Never call back into the stream from either operation.

### One presenter

```kotlin
suspend fun startView(
    stream: TileStream,
    base: TileLayer,
    viewport: SceneViewport,
    generation: Long,
): MirResult<Unit> {
    val result = stream.replace(listOf(base))
    if (result is MirResult.Err) return result
    return stream.update(viewport, generation)
}

fun drawTick(
    stream: TileStream,
    nowNanos: Long,
    present: (TileFrame) -> TileSubmission,
): MirResult<Unit> {
    val frame = when (val next = stream.acquire(nowNanos)) {
        is MirResult.Err -> return next
        is MirResult.Ok -> next.value
    }
    var result = TileSubmission.Dropped
    val finished: MirResult<Unit>
    try {
        result = present(frame)
    } finally {
        finished = stream.finish(frame, result)
    }
    return finished
}
```

Call `startView` with the drawing and `inspectionView` or the saved area and `areaView`. Call only `update` on subsequent camera moves. The presenter uses `frame.viewport` and `frame.graphics` together and reports actual submission errors separately. A successful `finish` acknowledges the release of a borrow even when the frame was dropped. Do not retain frame arrays in a Compose state flow. Existing asynchronous Android and iOS adapters need a bounded handoff or a pull on their submission thread before adopting this contract.

## Scheduling and image quality

- **Admission before dispatch.** Bound candidate visits and queued work across all layers. Intersect the inverse-rotated view with coverage. Use the closest scale that fits, reserving room on promotion. Order uncovered demand before detail and speculative work. Within a class, choose center-near regions before truncation, use stable layer and address tie breaks, and bound starvation. Keep useful reads when the view changes. Never launch a coroutine per candidate in an unbounded pyramid.
- **Cost before LOD.** Account for actual edge sizes, fallback images, previews, working buffers and retained frame references. Reserve a conservative upper bound before starting each read or paint. Readers and painters must obey declared bounds. A visible page and its replacement count simultaneously. Shared immutable images count once per allocation. A frame budget is distinct from resident memory. The host sets draw, image and upload ceilings for the base after reserving overlay capacity. For example, 48 images and 6 MiB of uploads leave at least 16 slots and 2 MiB for other work under the current [surface limits](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TextureSlotCache.kt). Count the mandatory base at cold upload cost. `maxVisibleBytes` separately caps selected base pixels even when resident. Optional promotion and backdrop draws still compete for the actual shared surface budget at staging. A strict partition of optional uploads requires a budget-aware staging API before promising that guarantee.
- **Large overview.** Try aligned pages at decreasing target resolutions when even the coarsest level exceeds admission. Grouping and sampling are independent. In the 33 × 34 regression, 8 × 8 pages with 16× reduction give 25 pages and 4,595,712 RGBA bytes. Preserve the 48-page and 6 MiB base caps. Prefer completing a central page with bounded workers to displaying hundreds of tiny quads. Publish immutable pages. Preserve healthy cells on a failed member and retry that member alone. A truncated prefix cannot count as full coverage.
- **Fallback and alpha.** Prefer exact content, then compatible ready fragments from other levels or an overview. Clip and subtract covered regions to avoid double painting. A transparent source pixel is covered. An unfinished cell is not. Settled absent cells must clear stale imagery. Filter premultiplied samples across aligned borders with neighbor support, preserve holes and apply layer opacity once. Never mix incompatible revisions as spatial fallback.
- **Transitions.** Preserve [current arrival behavior](../9_MAP_ENGINE.md#map-api-and-engine-limits) for eligible opaque textures. Reuse image identity and vary quad opacity on frame ticks. Keep the backdrop through the last fade. For translucent replacements switch atomically unless a tested, budgeted within-layer blend exists. Skip optional animation under pressure before sacrificing mandatory coverage. Use continuous textures for UV fragments. The current slot cache rejects explicit UVs on quadrant atlases. The existing graphics frame has one outgoing range. Limit crossfades to a single eligible layer until per-layer composition is proven. Keep labels and selection out of baked previews.
- **Storage.** Default to memory only. An optional host store can later supply an early preview keyed by content identity, grid, crop, style, output size, filter and renderer version. A corrupt entry is a miss. Never write incomplete pages or block source loading on persistence. This proposal adds no database, package migration or background job.

## Lifetime and implementation boundary

| Change | Keep | Invalidate or drain |
| --- | --- | --- |
| Pan, rotate or resize | Reusable source bytes and valid painted images | Obsolete placements, displaced requests and old viewport submissions |
| Paint change | Unchanged source data and compatible decoded geometry | Old paint jobs, styled pages and pending inspection state |
| Reader replacement | Cached bytes only under an identical trusted content identity | All reads on the retired registration before returning |
| New source revision or grid | Unrelated layers | Affected work and incompatible cache entries, including negative results |
| Surface replacement | Bounded CPU cache | Surface tokens, unconfirmed submissions and lost GPU residency |

Use an internal registration generation even if the host reuses a revision after removal. Match completions by stream, registration, source revision, address and unique attempt. Match painted output additionally by paint revision, dimensions, crop and sampling. Camera motion can reuse shared input but publication must use the current plan. A late A → B → A completion cannot satisfy a new A request. Require a changed source revision for changed source bytes, grid or profile. Require a changed paint revision for changed visual rules. Include layer and source identity in cache keys. A new reader instance retires its predecessor even when revisions match.

Use [TileRequests](../../mir/README.md#tile-requests) semantics for priorities, cancellation and exactly-once completion. The native [Session](../../mir/native/include/mir/core/session.hpp) ties work to an attachment. Extract its reusable demand logic or bind to a real attachment before reuse. Do not manufacture a surface for headless tests or run two authoritative schedulers. Cancellation retains the worker reservation until acknowledged. A worker must release native read access before posting to the owner. Never block that owner waiting for a callback that must run on it.

Keep planner and coverage math in C++. Pass bounded arrays of requests and completions through a versioned C interface with explicit counts, units, ownership and status. Kotlin bridges IO and cancellation. Avoid per-pixel callbacks and repeated RGBA copies. Preserve existing published entry points and supported build profiles. Document public Kotlin and native declarations and add runnable examples with each implementation step.

## Delivery and exit tests

Each step starts with failing tests and ends in its own local commit. The [BM-13 audit](NATIVE_MAP_RENDERER.md#bm-13-architecture-audit) defines provider and package compatibility. Track the [vector rollout decision and stream migration](../5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance) separately.

| Step | First test | Exit evidence |
| --- | --- | --- |
| TS1. Geometry and demand | Odd local image, 3:1 levels, clipped sparse map, rotated view, invalid scales and overflow | Deterministic reference plans without cartography headers. No false full coverage under a work cap. |
| TS2. Source lifetime | Cancel during read, paint and replacement drain, replace A → B → A, throw in a reader, detach and close twice | No late publication, duplicate completion, leaked permit or blocked teardown. Bounded queue and memory under rapid pan. |
| TS3. Image delivery | Missing, failed and transparent neighbors, thin strokes, partial edges, 33 × 34 overview | Compare to full-resolution CPU reference. Verify page cost, center priority, retry isolation and seam-free clipping. |
| TS4. Presentation | Slow presenter, failed submit, preview promotion, palette reversal, same-size surface replacement, lost context | No stale picks, opacity jumps, duplicate uploads or idle ticks. Verify one slot cache per context. |
| TS5. Independent consumption | Compile and run both examples, including a non-Bmaps host and a synthetic MVT schema | Kotlin cookbook, C ABI checks, published consumer, Android and iOS simulator checks. |
| TS6. Bmaps migration | Replay existing adapter and candidate with identical inputs and camera | Compare latency, visual parity, interaction, memory, uploads, labels and picking. Switch ownership one behavior at a time. Never issue duplicate live reads. |

The [paired iOS replay](../../core/map-engine/src/mirIosTest/kotlin/bes/max/bmaps/core/mapengine/TileStreamParityTest.kt) runs the adapter and stream sequentially. It compares settled draw geometry, UVs, RGBA bytes and opacity on a two-column synthetic raster, including a return to the first column. It covers one opaque or half-opacity layer per run. It leaves motion, overlapping layers, vector metadata, interaction and resource comparisons open. See [Stage 9.1 results](../5_IMPLEMENTATION_PLAN.md#rendering-ownership-and-correctness) for the migration decision.
