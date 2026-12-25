# Mir native map renderer implementation plan

This plan describes proposed work and retains earlier migration steps for traceability. [Map engine contracts](../9_MAP_ENGINE.md) and [viewer lifetime](../13_LIBRARY_AND_OFFLINE_VIEWER.md#offline-rendering-and-lifetime) remain authoritative. Mir renders the standard app. Keep Compose Multiplatform responsible for UI.

For a current change, start with the [implementation status](../5_IMPLEMENTATION_PLAN.md#current-implementation-status) and use only the relevant part of this plan.

| Area | Plan |
| --- | --- |
| Rendering | [Graphics decision](#graphics-decision), [delivery sequence](#delivery-sequence), [bgfx migration](#stage-64-make-mir-the-bmaps-renderer) |
| Map features | [Vectors](#stage-71-native-vector-rendering), [streaming](#stage-73-motion-and-tile-streaming), [graphics](#stage-8-extend-map-graphics), [terrain](#stage-9-explore-perspective-and-terrain) |
| Architecture and release | [Ownership](#stage-91-rendering-ownership-and-correctness), [distribution](#stage-10-prepare-independent-maven-distribution-m79m80), [conditional Direct reassessment](#stage-11-reassess-direct-graphics-conditional) |
| Review | [Checkpoints](#implementation-reviews), [criteria](#verification-and-decision-criteria), [prior decisions](#temporary-decision-log) |

## Agreed scope

- Develop Mir as an independent Gradle composite build rooted at `mir/`. Use Bmaps as the first integration and comparison host. Keep extraction to a separate repository possible from day one.
- Build a C++ engine for a continuous 2D plane without a fixed pixel extent. Add cartography above it. Deliver raster maps first, then dynamic geometry and vector tiles.
- Target Android 10 ([API 29](https://developer.android.com/guide/topics/manifest/uses-sdk-element)) for the library. Ship Vulkan and a working alternative in the same Android distribution. Target Metal on iOS.
- Prioritize visual fidelity, responsive gestures, smooth camera motion, bounded memory and idle power. Keep the public Kotlin API independent of graphics backends.

Set the Android API 29 library and sample floor and record the selected iOS library and sample floor during native build setup in M10. Use the [frozen M05 budgets](../../mir/README.md#m05-frozen-budgets) and obtain the [missing physical baseline](../../benchmarks/mir/README.md) before comparing Mir implementations. Bmaps currently targets Android API 30 as its minimum. Use a minimal standalone host to exercise API 29 until Bmaps itself supports it. Changing application compatibility requires a separate review.

## Ownership and dependencies

Give the included build its own settings, convention plugins, version catalog, CMake targets, tests, benchmarks, documentation and publishing coordinates. Use [explicit composite mode](../9_MAP_ENGINE.md#bmaps-with-maven-artifacts) for source development. Engineering and release coordinates use different groups. Verify standalone consumption from a local publication before extraction.

| Component | Responsibility |
| --- | --- |
| Portable C++20 core | Local coordinates, transforms, camera, animation, scene, resource budgets and frame planning. Host tests run without mobile SDKs or a GPU. |
| Cartography | Projection interface, tile matrices, coverage, wrap policy and geographic queries. Start with Web Mercator and local image coordinates. |
| Graphics implementation | Surface and device lifetime, shaders, uploads, drawing, presentation and recovery. |
| C ABI and bindings | Opaque handles, explicit buffer ownership, typed errors, cancellation and batched commands. JNI on Android and Kotlin/Native interop on iOS. Keep exceptions inside C++. |
| Kotlin and Compose | Camera commands, layer updates by stable ID, event flows, gestures, surface attachment and interactive UI overlays. |
| Bmaps adapter | Translate existing map contracts, package sessions and tile reads. Keep product policy in Bmaps. |

The library must work without Bmaps imports, Metro, application build logic, credentials, networking, package formats, MBTiles or Compose in the native core. The host chooses how to supply bytes. Close outstanding reads before releasing their source. Reject late completions by session and source revision. Keep app-specific storage, navigation and recording policy in Bmaps. Preserve the [umbrella boundary](../2_ARCHITECTURE.md#2-the-umbrella-pattern-shared) for iOS framework generation.

## Marker images

M41 should support a small image as either the whole symbol or one part of a marker. A photo inside a pin can have a circular crop while its border, pointer and label remain outside the clip. Expose the same image style to batch callers and the proposed declarative marker API.

Keep image identity and content revision separate from marker identity and style. Share a decoded texture or atlas region across compatible instances at the same resolution. Apply square, rounded rectangle and circle clips in marker-local coordinates on the GPU. Support centered crop and aspect-preserving fit without stretching. Use antialiased edges and prevent adjacent atlas entries from bleeding into the image.

Allow the corner radius to animate from zero to half the side of a square image slot. Keep the map anchor fixed during shape and scale changes. These changes must not trigger image decoding or texture uploads. Bound memory and uploads for unique images. Show a placeholder until the current image is ready and reject late results after replacement.

Test a non-square source in all three shapes, independent clipping of the photo and pin, picking at clipped corners, anchor stability and stale image replacement. In the 10,000-symbol replay, compare repeated images with distinct images and record texture allocations, uploads, peak memory and frame times.

### Photo stacks

Support a composite marker with one map anchor and stable photo IDs. Show a bounded stack of overlapping thumbnails with small per-image rotations. On selection, fan out the photos around the anchor. Animate from the current pose when the user reverses the transition. Pick the topmost visible photo using its current transform and clip. Preserve the selected photo by ID across reordering.

Keep the full collection in the data source. Request only the visible subset at the required resolution and reuse the image cache above. Test large collections, shared thumbnails, interrupted expansion, removal during loading and overlapping hit targets. Verify that panning and zooming keep the stack attached throughout the animation.

### Marker API proposal

Use a stable map object ID across three representations. Keep dense symbols in batches. Draw cached artwork with the map and update pose separately from content. Reserve live Compose for a small interactive set such as a selected card. The following Kotlin sketch describes intent only. It adds no dependency on Compose to the engine.

```kotlin
interface MarkerLayer {
    fun apply(changes: MarkerChanges)
    fun animate(id: MarkerId, target: MarkerPose, transition: Transition)
    fun pick(point: ScreenPoint, policy: PickPolicy): PickResult
}

// Proposed optional Compose adapter
@Composable
fun MarkerLayer.SelectedMarker(
    id: MarkerId,
    artworkRevision: Long,
    artwork: @Composable () -> Unit,
    card: @Composable (MarkerHit) -> Unit,
)
```

The owner approved [strict selection by default and explicit approximate selection](../../mir/README.md#animated-symbol-frames). Bmaps may opt into approximate picking for ordinary moving markers. Require confirmed poses for precision editing. The [presentation probe](../../mir/GRAPHICS.md#frame-identity-and-confirmation) tracks which paths can confirm a frame. Test delayed presentation, dropped frames, surface replacement and eviction.

A batch carries inserted, changed and removed IDs. One frame snapshot owns camera, local poses, z order and hit geometry. Retarget from the sampled pose. A Compose animation may coalesce scale and alpha updates per frame. Native transitions consume start and target commands. Rerecord artwork only after an explicit content or resolution change. A selected card keeps one focus owner. Keep its GPU preview until the replacement is ready, then exchange visibility and hit ownership together. The Compose-only demo does not establish a synchronized cross-renderer exchange. The owner accepted the hybrid architecture. Render batches and cached artwork in Mir during motion. Use live Compose for settled cards or a fixed panel. The owner approved [carrying the outstanding M28 checks into Stage 4 and M55–M56](../../mir/GRAPHICS.md#graphics-acceptance).

The prototype uses independent Compose and bgfx resources. The current bridge exposes neither an interoperable texture handle nor a completion fence. Android Vulkan/GLES and Apple Metal each need a verified producer, ownership transfer, format and alpha agreement, a completion signal and device-loss teardown before considering direct sharing. Start with bounded immutable pixel copies and measured upload traffic. Keep previews resident across motion. Use placeholders and defer low-priority misses when the working set exceeds the cache. Validate against the [measured workloads](../5_IMPLEMENTATION_PLAN.md#mir-graphics-evidence).

## Graphics decision

Own a small internal frame description. It carries a camera snapshot, ordered draw batches, clips, texture and buffer references, upload limits and the target surface generation. Keep graphics handles and synchronization private to each implementation. Avoid a general-purpose wrapper for every GPU operation.

| Implementation | Role | What to verify |
| --- | --- | --- |
| [bgfx](https://github.com/bkaradzic/bgfx) behind the frame description | C++ support for Vulkan, OpenGL ES and Metal. First implementation and retained reference. | [Frame buffering](https://bkaradzic.github.io/bgfx/internals.html), surface replacement, recoverable fallback, multiple views, alpha ordering, offline shader builds and size per ABI. |
| Direct Vulkan, Metal and EGL/OpenGL ES 3.0 implementations | Control over frame scheduling, uploads, synchronization and recovery. | Cost of three implementations, shader parity, validation and driver maintenance. Reconsider additional drivers in Stage 11. |
| [wgpu](https://github.com/gfx-rs/wgpu) or [Dawn](https://dawn.googlesource.com/dawn/) | Shared WebGPU programming model. | Verify native bindings, Android GLES coverage on the chosen revision, toolchain cost and artifact size before adoption. |
| [SDL GPU](https://wiki.libsdl.org/SDL3/CategoryGPU) | Portable render passes and resources. | Its documented GPU drivers lack the required Android GLES path. A separate fallback would still be needed. |

Implement bgfx first. Pin dependencies and review provenance and notices before integration. Continue on bgfx after M61.1. Retain Direct Vulkan as an opt-in experiment. Keep bgfx selectable as the reference in comparison builds. Record revisions, devices, traces, output images and decisions. Evaluate Mir with bgfx against MapComposeMP separately from any future migration to Direct. Neither decision is automatic.

### Android fallback and recovery

Use OpenGL ES 3.0 through EGL as the Android fallback in both implementations. Keep Vulkan optional in manifest filtering. Check the actual surface, driver capabilities, formats and pipeline creation before accepting a backend. Provide debug overrides for Vulkan and GLES and expose the selected backend and failure reason.

1. Pre-probe Vulkan, then validate actual initialization before accepting it. Clean up after recoverable initialization failures and try GLES within a bounded policy. Test both backends from the same package.
2. Recover ordinary surface loss in process. Stop presenting, invalidate stale surface work and reattach while retaining the camera and backend where possible. One process-wide bgfx coordinator owns shared state and surface registration. Start single-threaded, measure latency and keep threading behind the coordinator.
3. Persist an initialization marker before risky graphics startup. Clear it after healthy presentation or clean cancellation. For reported unrecoverable bgfx callbacks, including delayed fatal device loss, attempt to persist a separate runtime-fatal breadcrumb synchronously through a preconfigured native crash-safe mechanism before terminating. Keep the write bounded and best effort. Signal handlers perform no heavy work. Abrupt driver crashes, OS kills and write failures can leave no runtime-fatal marker. Follow the [bgfx fatal callback contract](https://raw.githubusercontent.com/bkaradzic/bgfx/master/include/bgfx/bgfx.h).
4. Before graphics initialization on restart, consume explicit fatal breadcrumbs on every platform. On Android API 30+, correlate persisted renderer identity and presentation state with native-crash evidence from the same process launch. Exclude OS kills, user termination, unknown exits and abandoned markers alone from crash counts. Use correlated evidence for bounded process-wide fallback to GLES or the host's safe renderer. Shared-session evidence cannot identify a causal surface or session. Document attribution gaps from missing or ambiguous exit records and unreported crashes. Provide a persistent manual safe-renderer override on API 29 and iOS. [Android ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo)
5. Reserve full in-process device reconstruction for the direct implementations. Retire the device generation, discard stale GPU handles and rebuild from logical scene state with bounded retries across affected surfaces. Direct Android rendering falls back to GLES after persistent recoverable Vulkan failure.
6. Return typed errors for exhausted recoverable paths. Verify Metal surface recreation, resource eviction and resume on iOS. Test recoverable errors separately from fatal process restart.

## Delivery sequence

Each step ID represents one atomic commit. Write the focused failing tests first and preserve their assertions. Use the English imperative subject as its commit subject. Within a stage, apply rows in order. Follow stage order, preserving existing IDs for traceability. After M61.1 proceed through 6.1–6.7, then 7–10 including 9.1. M62–M74 are conditional Stage 11 work. M56 remains open for production acceptance. Follow the [Stage 10 order and review rules](#order-and-review-rules) for distribution. Record missing evidence as pending and keep dependent gates open until it is supplied.

The owner accepted [M40](../5_IMPLEMENTATION_PLAN.md#mir-raster-evidence) for marker work with the [raster transition defaults](../../mir/README.md#raster-replacement-transitions). Carry the outstanding load and matched budget measurements to M56.

The owner limits iOS verification to the simulator because no physical iOS device is available. Apply this across all stages. Mark physical iOS timing, driver, thermal and memory evidence unavailable. Simulator results cover functionality and visual checks only.

The owner approved starting Stage 2 with M04 physical measurements outstanding. Collect them before measured renderer comparisons. The owner also approved provisional surface choices for M16 and M17 while physical checks remain open. Require physical acceptance and M27 reconfirmation before treating synchronization as proven.

Model and effort recommendations follow delivery risk. Use the recommendations in each stage for its own checkpoints. Owner evidence and approval requirements still apply.

The [implementation reviews](#implementation-reviews) section lists the recommended checkpoints.

### Stage 1. Bootstrap Mir and freeze baseline budgets (M01–M05)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M01 | Bootstrap the standalone Mir Gradle composite | Give `mir/` its own settings, convention plugins, version catalog and publication coordinates. Document standalone entry points and add a settings-level Bmaps inclusion and substitution smoke check. | Host checks verify Mir standalone and resolve it through the Bmaps composite with no renderer wiring. | GPT-6.2 Sol High |
| M02 | Add deterministic raster comparison fixtures | Keep fixtures in Mir's independent test module, reusable by both samples and Bmaps. Include an ordinary local image, a dense pyramid, sparse levels 8/11/14/17, date-line coverage, transparent layers, sharp labels and a high-contrast grid. | Host checks verify fixture checksums, tile matrices and expected coverage. | GPT-6.2 Sol Medium |
| M03 | Add a timestamped renderer replay | Replay camera inputs and tile completions with cold and warm caches, missing and corrupt tiles and delayed reads. Own the versioned replay and capture schemas in Mir's independent test module. Record unsupported scenarios. | Host replay reproduces event order and checkpoints. Capture schema distinguishes input, submission and actual presentation times and records the timestamp source. | GPT-6.2 Sol High |
| M04 | Record the MapComposeMP baseline | Capture input latency, frame timing, overlay drift, memory, package size and power in supported Bmaps scenarios on API 30 or later. Mark API 29 and other unsupported baseline cases for fixture-based acceptance. | Owner supplies devices, build settings, traces and reference images for supported cases. | GPT-6.2 Sol Medium |
| M05 | Freeze renderer acceptance budgets | Fix absolute owner-approved limits for overlay drift at specified pan, zoom and rotation velocities, per-ABI package size increase, recovery time and retry count, and API 29 sample startup, input-to-display latency and frame pacing. Freeze frame pacing, latency, image error, memory, uploads, idle power and geometry stress budgets. Use standalone fixture targets for unsupported MapComposeMP cases and measurements from M04 where available. | Owner approves the frozen budgets and measurement method before measured Mir comparisons. | GPT-6.3 Astra High |

### Stage 2. Build the native foundations and select mobile surfaces (M06–M17)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M06 | Add the portable C++20 CMake targets | Define core, graphics interface and headless test targets with public and private includes. Apply the repository's provenance rules. | Focused host CMake test runs without mobile SDKs or a GPU. | GPT-6.2 Sol Medium |
| M07 | Define native session and resource ownership | Define thread ownership, attach/detach/close order and cleanup after partial creation. Drain source reads before close and reject stale session, source and surface work. | Host lifecycle tests exercise repeated close, detached sessions and late completions. | GPT-6.3 Astra High |
| M08 | Define the Mir C ABI | Add versioning, opaque handles, batched commands, buffer ownership and typed status codes. Contain C++ exceptions at the boundary. | Host C consumer verifies layout, version, error paths and create/close semantics. | GPT-6.3 Astra High |
| M09 | Define the Mir Kotlin Multiplatform API | Expose camera commands, stable layer IDs, snapshots, bounded events, suspending byte sources and explicit session ownership without backend types. | Common host tests cover typed results, cancellation and closed sessions. | GPT-6.2 Astra High |
| M10 | Wire native mobile targets and deployment floors | Set the Android library floor to API 29 and select the iOS library floor. Document the required sample floors. Connect Gradle to CMake per Android ABI and expose iOS archives and C headers per Kotlin/Native target. Document the link path through Bmaps `:shared`. Require Android 16 KB compatibility through toolchain defaults or equivalent linker configuration and use the runtime page size where needed. [Android 16 KB compatibility](https://developer.android.com/guide/practices/page-sizes) | Host checks verify Mir ELF load-segment alignment. Owner verifies native linkage. | GPT-6.2 Sol High |
| M11 | Implement precise local-plane transforms | Use checked 64-bit tile addresses and precise local offsets. Rebase before GPU conversion and separate display scale from source resolution. | Host tests verify level-63 integer edges and overflow independently of level-52 geographic precision, plus negative coordinates and rebasing. | GPT-6.3 Astra High |
| M12 | Implement camera gestures and shared snapshots | Add pan, anchored pinch and rotation. Use one timestamped camera snapshot for drawing, hit testing and overlay projection. | Host replay verifies anchor stability and projection agreement across frames. | GPT-6.2 Astra High |
| M13 | Bind Mir to Android through JNI | Wire ABI calls, native library loading and buffer transfer/release through Android bindings. | Host tests exercise ABI ownership and owner smoke-tests JNI load and close. | GPT-6.2 Astra High |
| M14 | Bind Mir to iOS through cinterop | Link native artifacts through the C interface and document supported architectures. Preserve Bmaps framework generation in `:shared`. | Host ABI checks cover ownership and owner verifies framework linking and handle cleanup. | GPT-6.2 Astra High |
| M15 | Compare surface synchronization in minimal Compose hosts | Create minimal Android and iOS Compose probe hosts with disposable platform-local producers that draw identical timestamped references. Compare candidate surfaces for z-order, clipping, touch routing, resize, lifecycle and overlay drift at the frozen velocities. Measure actual presentation timestamps with platform or external instrumentation. | Owner records comparable traces and approves each selection against the frozen drift and lifecycle limits for reconfirmation with bgfx in M27. | GPT-6.3 Astra High |
| M16 | Finalize the Android API 29 Compose sample | Integrate the primitive approved in M15 into the standalone sample. Document z-order, clipping and touch behavior and route inputs and surface callbacks through the public API. | Owner verifies sample launch and attachment on API 29 and performs the first 16 KB sample runtime check in a separate Android environment. | GPT-6.2 Sol High |
| M17 | Finalize the iOS Compose sample | Integrate the Metal primitive approved in M15 into the standalone sample at the M10 floor. Document sizing, clipping and drawable ownership and wire the interactive overlay and navigation transitions. | Owner builds and launches the sample at the agreed floor. | GPT-6.2 Sol High |

### Stage 3. Prove bgfx feasibility and mobile rendering (M18–M28)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M18 | Pin bgfx and its build dependencies | Pin bgfx, bx and bimg revisions and checksums. Wire CMake and record packaged licenses and tool provenance. | Host dependency inputs resolve to recorded revisions and notice checks pass. | GPT-6.2 Sol Medium |
| M19 | Probe bgfx lifecycle feasibility | Use the selected sample surfaces, pinned bgfx and a clear-only harness. Probe process-wide reinitialization after clean shutdown, window replacement, concurrent surfaces and injected device loss in a disposable process with separate initialization and reported-fatal markers. Start single-threaded. | Owner records in-process surface recovery, recoverable reinitialization limits and fatal safe-launch behavior. Route reproduced limitations through the exception policy in M56. | GPT-6.3 Astra High |
| M20 | Build bgfx shaders offline | Pin the host shader toolchain and generate separate Vulkan, GLES and Metal shader outputs from shared fixture sources. Declare dependencies and package the generated variants. | Host checks verify target outputs and incremental rebuilds. Owner verifies the Metal toolchain and packaged shaders in an iOS build. | GPT-6.2 Sol High |
| M21 | Render the reference scene through bgfx | Create one process-wide coordinator for bgfx lifecycle and submission. Start single-threaded and keep thread policy internal. Submit the textured grid and translucent overlay through generation-tagged frame plans. | Host checks verify coordinator ownership, draw order, clips, limits and stale-work rejection. | GPT-6.3 Astra High |
| M22 | Smoke-test bgfx linking through Bmaps shared | Add an opt-in link-only smoke configuration for the bgfx-enabled Mir artifact through the Bmaps `:shared` framework. | Owner links `:shared` and verifies bgfx symbols resolve. | GPT-6.2 Sol Medium |
| M23 | Package bgfx Vulkan and GLES together on Android | Include both backends per ABI and keep Vulkan optional in manifest filtering. Pre-probe Vulkan, validate actual surface, formats, pipeline and initialization, and allow bounded fallback after recoverable failures. Expose diagnostics and overrides. | Owner runs Vulkan, forced GLES and recoverable Vulkan-init fallback from one APK, including API 29. | GPT-6.2 Astra High |
| M24 | Present bgfx frames through Metal on iOS | Connect drawable acquisition, resize and presentation to the iOS surface generation. | Owner captures the same grid on Metal and exercises resize and reattachment. | GPT-6.2 Astra High |
| M25 | Run multiple Mir surfaces concurrently | Allocate views and surface targets through the process-wide coordinator and isolate views, clips, surface generations and scene state. Exercise resize, clipping and touch routing in both samples. | Host tests isolate commands and owner verifies two simultaneous maps on each platform. | GPT-6.3 Astra High |
| M26 | Recover bgfx surfaces and safe launches | Recreate surfaces in process with generation checks and bound recoverable fallback. Persist renderer identity and presentation state, preserve reported-fatal breadcrumbs and apply the restart attribution policy before initializing graphics. Support persistent manual safe selection on API 29 and iOS. | Host faults cover pending uploads, exit correlation, crash deduplication and retry bounds. Owner separately tests delayed native aborts after healthy presentation, repeated crashes and ordinary OS kills, plus explicit fatal breadcrumbs, manual overrides and successful fallback. | GPT-6.3 Astra High |
| M27 | Synchronize sample overlays with presented frames | Use actual bgfx rendering and shared camera snapshots for the GPU reference and tracked Compose marker. Replay the M15 probes on both platforms with fast movement, clipping and navigation. | Owner reconfirms the M15 surface selections against the frozen limits using actual presentation timestamps, single-threaded input-to-display latency, overlay drift at the M05 velocities and touch behavior. | GPT-6.3 Astra High |
| M28 | Record the bgfx graphics bring-up gate | Capture single-threaded latency, frame buffering, in-process surface recovery, recoverable fallback, safe next launch, size per ABI and reference images across Vulkan, forced GLES and Metal. Check the spike results from M19, record reproduced limitations and resolve other bring-up blockers before adding raster features. | Host lifecycle checks pass. Owner accepts the sample evidence and approves any exceptions carried forward to M56. | GPT-6.2 Astra High |

### Stage 3.1. Investigate overlay synchronization and marker animation

Experimental follow-up to the [M28 findings](../5_IMPLEMENTATION_PLAN.md#mir-graphics-evidence) while the Stage 3 gate is open. Use the existing sample scenes. Keep the M01–M80 numbering and the M28 acceptance requirements. S1–S11 are experiments. The production implementation belongs to Stage 4. Write and run the focused failing tests before each implementation, preserve the assertions and commit each step separately.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| S1 | Identify displayed camera revisions | Encode the revision actually drawn by each of Mir and Compose in separate visible patches. | Captures distinguish matching, stale and missing revisions on both platforms. | GPT-6.2 Astra High |
| S2 | Measure signed frame and marker offsets | Decode both patches and marker centers from the same capture. | Synthetic pairs cover both directions, dropped frames and missing markers. | GPT-6.2 Sol High |
| S3 | Trace overlay scheduling across backends | Join camera, submission and display evidence for the M27 motions. | Identify which layer leads on Vulkan, GLES and Metal or record missing evidence. | GPT-6.3 Astra High |
| S4 | Compare overlay submission paths | Compare Compose draw timing and platform synchronization with a same-frame GPU marker anchored at its base. | Measure latency and drift independently. Keep the live overlay control and API 29 path. | GPT-6.3 Astra High |
| S5 | Animate marker appearance and movement | Prototype scale, fade, movement and rotation with interruptible transitions. | Verify anchor stability, retargeting and picking at the visible pose. | GPT-6.3 Astra High |
| S6 | Cache marker artwork and thumbnail clips | Compare cached Compose artwork and shared GPU images. Prototype [photo stacks](#photo-stacks). | Test clipping, fan reversal, hit order and upload reuse during motion. | GPT-6.2 Astra High |
| S7 | Drive marker properties from Compose | Compare native transitions with Compose-driven scale and opacity. | Count property updates, recompositions and texture uploads. | GPT-6.2 Astra High |
| S8 | Exercise dynamic artwork and live markers | Compare changing texture content with interactive Compose controls. Assess shared GPU texture feasibility. | Record update cost, latency, gesture routing, accessibility and platform limitations. | GPT-6.3 Astra High |
| S9 | Transition between marker representations | Promote a selected symbol to a detailed marker and a live card. | Preserve identity, focus and position without blank or duplicate frames. | GPT-6.3 Astra High |
| S10 | Replay dense marker scenes | Exercise 1,000, 10,000 and 100,000 objects with shared and unique images. | Report visible and animated counts, memory, uploads, frame times and drift. Treat counts as workloads. | GPT-6.2 Astra High |
| S11 | Record the marker architecture decision | Compare batch symbols, cached markers and live UI. Propose the Kotlin API and split production work into atomic steps. | Document supported paths, unresolved constraints and owner decisions before M29. | GPT-6.3 Astra High |

### Stage 4. Deliver standalone raster and geometry (M29–M44)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M29 | Add local-image and Web Mercator cartography | Define projections, tile matrices, coverage, wrap and geographic queries above the plane. | Host checks cover image coordinates, date-line wrap, edge tiles and level-52 geographic round trips. | GPT-6.2 Astra High |
| M30 | Implement camera animation and following | Add inertia, fit, flight and location follow. Preserve velocity on compatible retargets and let gestures take over immediately. | Host trajectories verify fit, retargeting and interruption. | GPT-6.3 Astra High |
| M31 | Render frames on demand | Request frames for input, animation, changed content and surface events. Coalesce invalidation and stop work at idle. | Host fake-clock tests verify wakeups, idle and detached surfaces. | GPT-6.2 Astra High |
| M32 | Plan visible tiles from explicit coverage | Accept sparse available levels, per-level coverage, tile dimensions and forced level selection. Bound visible work without dropping source levels. | Host checks cover sparse pyramids, overzoom and wrapping under fixed work limits. | GPT-6.3 Astra High |
| M33 | Schedule and cancel tile requests | Prioritize uncovered visible areas, then visible detail and bounded directional prefetch. Deduplicate and cancel superseded reads. | Host replay verifies priority, cancellation and no late delivery after a revision change. | GPT-6.3 Astra High |
| M34 | Decode tile bytes within bounded queues | Validate encoded sizes, dimensions and decode outcomes. Limit IO, decode, staging and upload work independently. | Host tests cover corruption, oversized input and backpressure under slow reads. | GPT-6.2 Astra High |
| M35 | Enforce CPU and GPU resource budgets | Account for encoded, decoded, staging and GPU bytes and replacement overlap. Evict on memory pressure and release duplicate copies. | Host tests verify accounting, eviction order and peak caps. | GPT-6.3 Astra High |
| M36 | Fill uncovered regions from cached tiles | Plan ready-only rendering with valid ancestors or cached descendants clipped to uncovered regions. Distinguish transparent imagery from unavailable data. | Host fixtures verify no blocking, double coverage or false substitutions. | GPT-6.3 Astra High |
| M37 | Composite ordered raster layers | Apply visibility and independent opacity. Blend old and new imagery within each layer, then apply opacity once with premultiplied alpha and defined color space. | An independent CPU compositing oracle produces expected pixels for alpha, ordering and replacement continuity. Owner compares GPU captures to those pixels. | GPT-6.3 Astra High |
| M38 | Preserve tile edges during filtering | Handle texture borders and sampling under fractional zoom and rotation. | Owner compares grid and label captures on all bgfx paths against image tolerances. | GPT-6.2 Astra High |
| M39 | Tune raster transitions with fixture replays | Compare instant replacement and short adaptive transitions for photos and labels within the same layer and budget. | Host checks verify interruption behavior and owner records comparison captures and chosen transition. | GPT-6.2 Sol High |
| M40 | Verify the standalone raster gate | Run local image, dense and sparse scenes with delayed completions and memory pressure. Check coverage, seams, opacity and gesture responsiveness. | Host replays confirm bounded work. Owner accepts device captures and timings against M05, with any approved bgfx exceptions recorded for M56. | GPT-6.2 Astra High |
| M41a | Apply stable symbol deltas | Batch insert, update and remove by ID. | Compare incremental state with full rebuilds. | GPT-6.2 Astra High |
| M41a.1 | Establish presentation capabilities | Probe frame identity and confirmation by backend and surface generation. | Verify GLES, Vulkan and Metal results, including unsupported confirmation. Review strict and approximate selection with the owner before M41b. | GPT-6.3 Astra High |
| M41b | Animate and pick displayed poses | Sample transitions and inverse hits from the same frame. | Interrupt movement and replay overlapping hits with delayed, lost and evicted presentation records. | GPT-6.3 Astra High |
| M41c | Bound marker image residency | Implement [marker images](#marker-images) with revision checks, eviction and upload quotas. | Reject stale callbacks, pin in-flight resources through GPU completion and verify placeholders and deferred misses under quota. | GPT-6.3 Astra High |
| M41d | Clip local marker images | Apply crop, fit and animated masks. | Verify atlas edges and hit parity across backends. | GPT-6.2 Astra High |
| M41e | Animate bounded photo stacks | Implement [photo stacks](#photo-stacks) over shared images. | Reverse, reorder and remove during loading. | GPT-6.2 Astra High |
| M41f | Cache declarative artwork | Record the optional Compose adapter into versioned pixels. | Pose-only animation causes zero reuploads. | GPT-6.3 Astra High |
| M41g | Transfer active marker interaction | Keep moving artwork in the GPU batch. Promote one settled ID to a live card or fixed panel under the approved M28 policy. | Verify exclusive hit ownership, focus and every intermediate frame on both platforms. | GPT-6.3 Astra High |
| M41h | Replay production marker loads | Run shared and unique workloads on actual backends. | Owner measures 10,000 symbols, physical drift, uploads and memory. | GPT-6.2 Astra High |
| M42 | Append tracks in immutable geometry blocks | Draw independently segmented paths and update only the open block on append. | Host checks verify completed blocks stay intact. Owner measures a million-point track. | GPT-6.2 Astra High |
| M43 | Fill and pick clipped polygons | Tessellate polygon fills, preserve stroke and alpha order and align picks with visible geometry. | Host geometry fixtures and owner reference captures cover clipping and translucent overlap. | GPT-6.3 Astra High |
| M44 | Verify independent Mir publication | Publish to a local repository and resolve the same coordinates from clean consumers with substitution disabled. Verify before Bmaps renderer integration in M49. Document the API, toolchains, notices and release process. | Host resolution tests and owner builds of both samples verify standalone consumption. | GPT-6.2 Sol High |

### Stage 5. Integrate with Bmaps and stabilize bgfx (M45–M56)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M45 | Isolate MapComposeMP size limits from raster addressing | In `MapConfig` and `TilePyramid`, separate logical coverage, checked Long tile addressing and configuration validity from the legacy Int pixel extent. Confine the `engineSize()` constraint to MapComposeMP adaptation. | Host tests verify checked level-63 integer addresses and overflow independently of legacy size limits and level-52 geographic precision. | GPT-6.2 Astra High |
| M46 | Isolate legacy offline pyramid fitting | In `OfflinePyramid`, preserve package coverage and available levels for Mir. Apply legacy window fitting and the size check only when deriving the MapComposeMP configuration. | Host tests cover sparse, wrapped and oversized offline regions and unchanged legacy selections. | GPT-6.2 Sol High |
| M47 | Isolate legacy world tile window fitting | In `WorldTileWindow`, separate logical world coverage and addressing from MapComposeMP zoom truncation and viewport windows. | Host tests verify full supported levels for Mir and equivalent legacy window movement. | GPT-6.2 Sol High |
| M48 | Remove engine size from annotation clustering | In `AnnotationClusterer`, derive distances and spatial bounds from logical coordinates and camera scale, with precise local offsets at extreme zoom. | Host tests verify existing cluster membership and expansion on ordinary maps and large extents beyond legacy dimensions. | GPT-6.2 Astra High |
| M49 | Wire Mir into Bmaps as an experimental renderer | After standalone publication in M44, add composite substitution and a debug selector on the shared renderer contracts. Resolve dependencies through Bmaps ownership and keep MapComposeMP as the production default. | Host contract tests verify adapter selection and coordinate translation. | GPT-6.2 Sol High |
| M50 | Adapt online Bmaps tile sources | Bridge provider reads and retained viewport. Keep credentials and network policy in Bmaps and scope renderer sessions independently of Compose attachments. | Host tests cover source cancellation and viewport retention. Owner verifies online viewing. | GPT-6.2 Sol High |
| M51 | Adapt offline Bmaps package sessions | Bridge package tile reads, raster layers and viewport retention. Drain reads before releasing package sessions and discard stale completions. | Host teardown tests cover repeated open/close and revision changes. Owner verifies offline viewing. | GPT-6.3 Astra High |
| M52 | Bridge viewer camera and Compose interactions | Expose retained camera state and map taps. Keep callouts and controls interactive and wire the existing Mir geometry, including synchronization-sensitive GPU symbols. | Owner verifies gesture routing, callout interaction and drift in the same packages through both adapters. | GPT-6.2 Astra High |
| M53 | Adapt package-free activity review | Attach Mir's existing geometry and camera to activity review without a package or raster source. Keep activity policy in Bmaps. | Host checks verify geometry-only sessions. Owner verifies package-free review after geometry and viewer interaction are wired. | GPT-6.2 Sol High |
| M54 | Verify Bmaps feature parity through bgfx | Compare online/offline maps, viewport retention, package-free activity review, route editing, clustering, callouts and navigation against MapComposeMP after M53. | Owner supplies a parity matrix for both platforms and records any approved bgfx exceptions for M56. Host contract tests cover applicable regressions. | GPT-6.2 Sol Medium |
| M55 | Add sustained bgfx lifecycle replay | Repeat open/close, resume, concurrent surfaces and recovery under load. Track whether allocations and presentation stabilize across cycles. | Host stress checks pass. Owner runs meet M05 budgets or have documented bgfx exceptions for M56. | GPT-6.2 Sol High |
| M56 | Record the bgfx stability gate | Pin the bgfx reference and record parity, frozen-budget results and owner evidence for samples and Bmaps. Give demonstrated bgfx limitations an owner-approved exception with a reproducer, impact and direct-backend acceptance check. Carry those exceptions into mandatory direct work. | Owner signs off each exception and the remaining stability evidence. Keep bgfx selectable in comparison builds and enter direct work with approved exceptions recorded. | GPT-6.3 Astra High |

### Stage 5.1. Hybrid markers and offline comparison builds (M56a–M56v)

Deliver an installable Android build and a processed TestFlight build of the existing Bmaps app. Both include the same offline scene and two comparison screens. This work supplies additional M54–M56 evidence. It does not close M56, approve migration, change normal builds or switch bgfx backends at runtime. Keep Mir independent of Bmaps. Use the existing viewer, package reader and map-engine boundaries for the lab.

#### Comparison screens

- **Single map.** Start on the real offline map. One clearly labeled control swaps Mir and MapComposeMP in place. Preserve geographic center, ground resolution, selection, expanded object, visibility, density, scenario, animation time and paused state. Preserve the last visible frame during preparation, retire stale callbacks and recover to the working renderer on failure. Show the actual active renderer.
- **Split map.** In portrait put Mir above MapComposeMP. In landscape put Mir on the left. Give each half the same usable map dimensions with one shared control strip outside both. Provide zoom in/out, four directions with press-and-hold, reset, pause and replay. A pinch or drag on either map also drives both. One controller owns the gesture, normalized focal point and camera timeline. Apply the same world pose to both panes without feeding renderer callbacks back into the controller. Match ground resolution using actual pane dimensions and common zoom limits. Preserve the pose on rotation. Report divergence and loading independently. Mount exactly one Mir raster surface and one MapComposeMP host. Release the single-screen Mir host before opening split view.
- **Shared scene.** Bundle a compact, redistributable real raster pyramid with several zoom levels, route and points of interest, licensed example photos, attribution, checksums and a deterministic object seed. Use a single read-only source with independent reader lifetimes. No account, GPS, tile service, personal media or import is needed on first launch in airplane mode. Keep demo state separate from the user's library. Provide a guided tour and direct presets for dense points, animated Compose cards, hybrid selection, clipped photos and stacks, clusters, tracks and editing.
- **Fair comparisons.** Use the same input IDs, styling intent, tile bytes, camera path and time. Offer a raster-only baseline and matching object scenes. Label each rendering path, any fallback, clustering and actual visible counts. If a stress preset exceeds a renderer's safe capacity, report it explicitly. Never silently thin one side or substitute Mir for the reference. Measure each renderer separately with the other detached. Split view measures synchronization and visual differences under shared load.

#### Delivery steps

Write focused failing tests before each implementation step. Keep each row in one local commit. Separate archive validation from external delivery. Use the existing review sequence of Gemini Neon High followed by fixes and Claude Opus at each checkpoint, with GPT-6.3 Astra High adjudication.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M56a | Isolate the comparison distribution configuration | Audit existing Mir symbols and parity gaps. Add an explicit lab build option for Android and the existing Bmaps iOS target. Unblock the Shared release framework only for that option. | Verify the build matrix, arm64 device archive and native linkage early. Ordinary release excludes lab routes, assets and Mir. | GPT-6.3 Astra High |
| M56b | Bundle a reproducible offline map and photos | Prepare a fixed local package and image manifest with redistribution rights, attribution, size and hashes. | Check decoding, actual coverage at every tour stop, edge tiles, notices, no personal metadata and zero network reads. | GPT-6.2 Sol High |
| M56c | Define the shared comparison scene | Build stable scenario IDs, deterministic objects, camera tracks, clock, selection and density presets. | Replaying a seed yields identical IDs and world coordinates for both consumers. | GPT-6.2 Astra High |
| M56d | Host the switchable offline map | Add the lab entry and single-map screen. Recreate the adapter on one tap using a retained logical scene. | Switch mid-load, mid-gesture and on a selected object. Verify rollback, cancellation and repeated switching without growth. | GPT-6.3 Astra High |
| M56e | Synchronize two map cameras | Translate a single world pose into both renderer conventions. Serialize input and reject stale acknowledgments. | Replay fractional zoom, off-center pinch, drag and reversal from either pane. Check bounds, feedback loops and projected landmark error. | GPT-6.3 Astra High |
| M56f | Display a responsive split comparison | Implement equal panes, renderer labels, shared zoom, directional scroll, reset and replay controls. | Check portrait, landscape, resizing, backgrounding and return to single view. Verify both panes move together. | GPT-6.2 Astra High |
| M56g | Expose marker modes and bulk updates | Adapt native, Compose and hybrid APIs with stable keys, incremental batches and viewport culling. | Check bounded work, removal, identity and changed-only updates without per-point composition for native layers. | GPT-6.3 Astra High |
| M56h | Connect icon and animation batches | Reuse Mir artwork, SVG and pose support. Add growth, shrink, fade, spring, pulse, move, rotate, morph, crossfade and orbit presets. | Check interruption, fixed anchors, reduced motion and idle submissions. | GPT-6.2 Astra High |
| M56i | Display clipped photos and groups | Integrate circle, square, rounded and pin masks, stacks, fan, grid, count badges, borders, shadows and placeholders. | Verify crops, alpha, image replacement, hit shapes, decode bounds and eviction under pressure. | GPT-6.2 Astra High |
| M56j | Showcase interactive Compose artwork | Provide animated cards and live custom markers. Cache opt-in static Compose artwork as shared textures. | Invalidate snapshots on density, theme, locale or content changes. Keep interactive nodes live and accessible. | GPT-6.2 Astra High |
| M56k | Transfer selection between native and live markers | Coordinate readiness, animation, focus, picking and drag ownership during promotion and return. | Check exactly one visible and tappable owner through zoom, cancellation, disposal and delayed presentation. | GPT-6.3 Astra High |
| M56l | Stabilize object density and clustering | Connect spatial queries, priority, collision handling, configurable clustering, detail thresholds and animated expansion. | Check stable membership, wrap, decluttering and explicit unclustered mode. | GPT-6.3 Astra High |
| M56m | Render position and navigation symbols | Integrate location, bearing, accuracy, start and finish with deterministic replay in the lab. | Compare turns, stale fixes and interrupted follow without location permissions in the demo. | GPT-6.2 Astra High |
| M56n | Integrate viewer objects and selected cards | Move ordinary pins and clusters to native batches with hybrid selection and Compose callouts. | Verify styles, actions, overlap, selection and layer visibility in real packages and the reference renderer. | GPT-6.2 Astra High |
| M56o | Integrate track and editing handles | Connect review cursors, vertices, dragging and editing transitions to the same API. | Check drag coordinates, undo, cancellation, hit priority and no mutations outside the lab. | GPT-6.2 Astra High |
| M56p | Add comparison presets and diagnostics | Expose 100, 1k, 10k, 50k and 100k objects, motion count, marker mode, photos and clustering. Display frame times, FPS, memory, submissions and uploads where measurable. | Distinguish loaded, visible and drawn counts, missing metrics and unsupported combinations. | GPT-6.2 Sol High |
| M56q | Replay paired offline workloads | Automate seeded cold and warm runs with identical camera paths, delayed reads, touch gestures and checks for holes, drift and lost selections. | Compare solo runs separately from split runs. Retain anonymized evidence and assess M05 budgets. | GPT-6.3 Astra High |
| M56r | Verify comparison builds on mobile hosts | Exercise both screens on Honor and iPhone simulator with real two-pointer gestures and rotation. | Verify offline first launch, both engines, content identity, lifecycle, package safety and installable APK. Record physical iOS evidence separately. | GPT-6.2 Astra High |
| M56s | Prepare the Bmaps TestFlight archive | Use the existing app record and bundle ID `bes.max.bmaps.Bmaps`. Check available build numbers, signing, entitlements, native symbols, privacy, notices, size and test notes. | Validate the signed device archive with lab resources and both renderers. No new accounts, credentials or separate app record. | GPT-6.3 Astra High |
| M56t | Document the offline comparison tour | Include localized entry hints, test steps for both screens, known limitations and feedback prompts. | Verify testers can reach each example from a clean install without setup. | GPT-6.2 Sol Medium |
| M56u | Verify the final distribution artifacts | Rebuild and validate the final APK and archive including the tour. Record artifact identity, checksums and rollback steps. | Recheck normal release isolation, installation over existing data and final archive contents. | GPT-6.3 Astra High |
| M56v | Record TestFlight processing and comparison results | Wait for the owner to accept the local candidate before any further upload or distribution change. Upload the accepted build to the existing Bmaps TestFlight record and verify processing and availability. Keep public release and new tester invitations out of scope. | Record actual version, build, status, Android artifact and outstanding device evidence. A local archive or upload receipt alone does not close this step. | GPT-6.3 Astra High |

### Stage 5.2. Measure frame delivery and stabilize large scenes (M56w–M56ak)

Keep the accepted 1.13 (116) comparison as the baseline. A catalog of 100,000 points is required. One million points is exploratory. The M05 symbol workload remains 10,000. Report loaded, queried, grouped, omitted and drawn counts separately. Preserve [M05 thresholds](../../mir/verification/budgets-v1.json) and the [normal viewer contract](../15_ANNOTATIONS_AND_GEOJSON.md#compact-map-object-clustering). Mir must work on a plane without Bmaps or geographic types.

Write the regression or acceptance test before each step. Each row is a separate commit. Use GPT-6.3 Astra High for architecture, risk decisions and review triage where available. Review checkpoints run Gemini Neon High followed by fixes and Claude Opus. Allow at least 15 minutes for large CLI reviews. A timeout is an incomplete review. Check availability before substituting an independent reviewer.

| ID | Commit subject | Scope and exit checks | Suggested model |
|---|---|---|---|
| M56w | Measure frame delivery by source | Distinguish frame clock, submission and actual presentation. Report percentiles and unavailable counters. Test gaps, stale generations and refresh changes. | Astra High |
| M56x | Index the complete planar cluster catalog | Build a native spatial hierarchy. Verify deterministic IDs, pan invariance, filters, incremental updates, coincident anchors, outliers and 100k queries. | Astra High |
| M56y | Expose bulk clustering to mobile clients | Bridge one batch per operation and test ownership, error handling and closure. Support group keys and permanent per-object exclusions. | Astra High |
| M56z | Plan zoom, spider and list actions | Test overlapping points, edge bounds, scale limits, hit targets and list overflow. | Astra High |
| M56aa | Animate cluster transitions and marker detail | Test interruptible split and merge, manual override and threshold hysteresis. | Astra High |
| M56ab | Cluster the entire lab scene off the UI thread | Exclude the navigator and selection before grouping. Test both panes, stale results, counts and picking. Bound displayed UI independently of the catalog. | Astra High |
| M56ac | Integrate cluster expansion and animated detail | Offer automatic or manual detail, keep real coordinates and callbacks during expansion and reversal. Exercise zoom, spider and list in both panes. | Astra High |
| M56ad | Expose comparable diagnostics in Mir Lab | Show source and population beside measurements. Avoid collecting when disabled. | Astra High |
| M56ae | Automate repeatable workload comparisons | Cover raster, dense, animated, photo, cluster, live updates, hybrid, geometry and mixed stress. Reject mismatched workloads and incomplete presentation traces. | Astra High |
| M56af | Reproduce raster discontinuities and optimize measured bottlenecks | Replay rapid reversals, combined gestures, missing tiles, cold reads, opacity, eviction and pressure. Compare before and after each justified change. | Astra High |
| M56ag | Switch offline viewer renderers in acceptance builds | Reuse real saved objects. Preserve camera, selection and package lifetime. Keep location independent. Verify fallback and isolation. | Astra High |
| M56ah | Verify the hybrid viewer with real packages | Run focused device checks, animation, tapping, rotation and recovery. Install the local candidate without deleting offline data. | Astra High |
| M56ai | Compare isolated release workloads | Three 60-second runs per supported backend, refresh and cache state. Record pacing, input latency, drift, memory, uploads, idle, power and recovery with unavailable evidence explicit. | Astra High |
| M56aj | Deliver the acceptance candidate | Keep local builds separate from external distribution. Await explicit acceptance before TestFlight or further declarations. | Astra High |
| M56ak | Record M56 evidence and open limitations | Require owner approval of measured exceptions with reproducers and direct backend checks. Missing evidence leaves M56 open. | Astra High |

### Stage 6. Evaluate Direct Vulkan (M57–M61.1)

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M57 | Lock graphics selection at process initialization | Lock the implementation and backend at process graphics initialization. Reject conflicting session requests with typed errors and require a restart for manual switches. Preserve coordinated automatic fallback and direct device reconstruction across affected surfaces. Keep bgfx selectable in comparison builds and preserve the Bmaps default. | Host tests verify conflicting requests, restart-only overrides, coordinated fallback and reconstruction. Diagnostics report the active implementation and backend. | GPT-6.3 Astra High |
| M58 | Pin direct shader compilation and binding metadata | Pin shader toolchains and SDK inputs. Use SPIR-V reflection as canonical resource metadata. Generate GLES name-to-slot mappings and bind sampler units and uniform blocks explicitly after driver linking. Generate Metal sources and binding metadata. [GLES 3.0 specification](https://registry.khronos.org/OpenGL/specs/es/3.0/es_spec_3.0.pdf) | Host checks validate generated sources, binding maps and resource layouts against canonical metadata for all three targets. Owner verifies pinned Metal compilation and device pipeline reflection. [Apple Metal compilation guide](https://developer.apple.com/documentation/metal/building-a-shader-library-by-precompiling-source-files) | GPT-6.3 Astra High |
| M59 | Render the reference scene with direct Vulkan | Own device, swapchain, shader pipeline, basic uploads, synchronization and presentation for one Android surface. | Owner presents the grid with validation enabled and verifies clean teardown. | GPT-6.3 Astra High |
| M60 | Match direct Vulkan raster and geometry output | Implement frame batches, tile sampling, layer blending, clipping and geometry on Vulkan. | Owner compares Vulkan captures to the oracle and bgfx reference. | GPT-6.2 Astra High |
| M61 | Recover concurrent direct Vulkan surfaces | Isolate swapchains and coordinate device generations and bounded reconstruction across attached views. | Host faults cover stale work. Owner verifies resize, reattach and injected device loss with two surfaces. | GPT-6.3 Astra High |
| M61.1 | Decide whether to extend Direct beyond Vulkan | Compare forced bgfx Vulkan and Direct Vulkan on Honor with the same optimized build settings, scene, warmup and repeated gestures. Keep bgfx available. | Record presentation distributions against M05, parity evidence, regressions and missing measurements. Pause before GLES and Metal if the case is inconclusive. | GPT-6.3 Astra High |

See the [M61.1 decision](../5_IMPLEMENTATION_PLAN.md#mir-integration-and-stability) before starting M62. M61.1 is an investment decision. Require two repeatable improvements without material regressions, or a demonstrated bgfx blocker or essential unsupported feature. Candidate thresholds are 20% lower CPU preparation time, 15% lower GPU time, 20% lower latency, 20% lower CPU or GPU memory, 15% lower energy, 50% more symbols at equal pacing or 30% smaller isolated native binaries. Frame intervals alone cannot establish any of these gains. M70–M72 still govern migration to Direct.

### Stage 6.1. Integrate Mir throughout Bmaps

Deliver a daily-use comparison build first. Keep MapComposeMP available and preserve the ordinary default. Extend the existing viewer integration. Keep application storage, provider credentials and navigation policy in Bmaps.

Use the same fixtures for both adapters. The host fixture exercises camera conversion, layer selection and object admission without starting a GPU. Confirm UI and device behavior separately.

| Scenario | Shared expectation | Boundary to exercise |
| --- | --- | --- |
| Online | Replace provider while a request is pending and keep the geographic focus. | Isolate fixture and provider sessions. No credential substitution on failure. |
| Offline | Open local tiles, hide a layer, reorder relief and change opacity while zooming. | No network reads. Explicit levels or regions where the reference pyramid cannot represent the full extent. |
| Editing | Select a grouped object, move a vertex, switch renderer, undo and save once. | Reject taps from the retired generation. Preserve the active draft. |
| Navigation | Follow GPS, pan away, resume and select a recorded track position. | Keep the cursor independent from clusters and distinguish automatic moves from gestures. |
| Recovery | Replace the surface or force initialization failure. | Preserve selection and map position within the target scale limits. A north-up renderer cannot reproduce arbitrary rotation. |

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61a | Define Bmaps renderer parity fixtures | Inventory online, offline, editing and navigation flows. Record current behavior and unsupported combinations. | Run the same camera, object and layer scenarios against both adapters. | GPT-6.2 Sol High |
| M61b | Unify raster source adapters | Connect online requests and offline packages to Mir with cancellation and stable tile identities. | Verify cache hits, offline isolation, cancellation and rapid source replacement. | GPT-6.3 Astra High |
| M61c | Compose raster layers and relief | Preserve alignment, order, opacity, elevation overlays and existing imagery through tile and map transitions. | Compare mixed layers, clipped edges, missing tiles and interrupted pinch zoom. | GPT-6.3 Astra High |
| M61d | Unify camera gestures and commands | Combine focal zoom, pan, inertia and rotation. Allow gestures to interrupt camera commands. Keep projection separate for future pitch. | Replay multi-touch gestures and check focus, inverse projection and rotation across wrap boundaries. | GPT-6.3 Astra High |
| M61e | Bridge saved objects to hybrid rendering | Render pins, photos, groups, paths and polygons. Preserve clustering exclusions, LOD, selection and accessible callouts. | Verify membership, hit targets and stable anchors on real saved objects. | GPT-6.2 Astra High |
| M61f | Preserve geometry editing across renderers | Route selection, vertex changes, undo and save through the existing editor. | Round-trip edits under rotation and renderer switches without duplicate writes. | GPT-6.3 Astra High |
| M61g | Integrate live navigation and track playback | Follow GPS smoothly, draw routes and recorded tracks, preserve free camera and never cluster the navigation cursor. | Replay movement, heading changes, GPS gaps and manual follow cancellation. | GPT-6.2 Astra High |
| M61h | Verify Bmaps switching and recovery | Exercise both renderers in a comparison build including failure rollback and lifecycle transitions. | Preserve map, camera, layers, selection and edits. Record remaining parity gaps before optimization. | GPT-6.3 Astra High |

### Stage 6.2. Optimize large scenes

Profile the integrated flows on bgfx. Require a 100,000-object dataset with explicit visible, submitted, grouped and omitted counts. Keep one million exploratory.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61i | Locate large-scene frame costs | Replay the same pan, pinch and rotation with dense and clustered data. Separate preparation, bridge, upload and presentation costs. | Record a short optimized baseline with the actual backend, cache state and admissions. | GPT-6.3 Astra High |
| M61j | Update only changed scene data | Reuse spatial queries and retained geometry. Invalidate changed objects, styles and visible regions incrementally. | Compare with a full rebuild after edits, camera changes and cancellation. | GPT-6.3 Astra High |
| M61k | Reduce native transfers and draw overhead | Batch Kotlin and C++ updates. Evaluate instancing on supported backends and keep it only if measured gains justify it. | Compare bytes, allocations, draw counts, memory and pixels at equal admissions. | GPT-6.3 Astra High |
| M61l | Stop idle work and verify frame pacing | Suspend unchanged scenes and resume on input, animation or data. Compare before and after at 60, 90 and 120 Hz where available. | Report actual presentation, latency, drift and idle work. Track missing M56 evidence separately. | GPT-6.3 Astra High |

### Stage 6.3. Stabilize the API and animations

Keep the continuous 2D engine independent of cartography. Provide a Kotlin API and optional Compose integration usable outside Bmaps.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61m | Expose reusable scene and camera APIs | Define stable identities, ownership, layers, geometry, marker images, picking and per-object cluster and LOD overrides. | Compile a map and a non-geographic image viewer without Bmaps dependencies. | GPT-6.3 Astra High |
| M61n | Animate native scene objects | Support scale, fade, movement, rotation, pulse, spring, path reveal and image crossfade on a common clock. | Replay interruption and cancellation without moving fixed anchors or scheduling idle frames. | GPT-6.2 Astra High |
| M61o | Coordinate hybrid marker transitions | Animate cluster splits, merges and LOD changes. Preserve custom Compose animations and selection through handoff. | Check rapid zoom, reduced motion, stable picking and no duplicate objects. | GPT-6.3 Astra High |

### Stage 6.4. Make Mir the Bmaps renderer

Keep bgfx and Mir Lab. Archive the last dual-renderer revision and its measurements for comparison. Removing MapComposeMP from the application and migrating from bgfx to Direct are independent decisions. Keep M56 release evidence and owner acceptance separate from source migration.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61p | Audit remaining MapComposeMP dependencies | Inventory online, offline, editing, tracking, activity review, fixtures, lab, build variants and CI. Record unsupported inputs and the rollback revision. | Reproduce parity gaps with focused fixtures. | GPT-6.3 Astra High |
| M61q | Default Bmaps screens to Mir | Wire every map entry point to Mir and retain the reference adapter temporarily for recovery. | Verify camera, package, selection and navigation continuity across reopen and restore. | GPT-6.3 Astra High |
| M61r | Recover map sessions within Mir | Handle unavailable surfaces, context loss, Android Vulkan to GLES fallback and Metal restart. Bound retries and present a recoverable error on exhaustion. | Inject failures, reject stale callbacks and preserve edits and camera state. | GPT-6.3 Astra High |
| M61s | Remove the MapComposeMP adapter | Retire switching, legacy fitting and fallback paths, dependency and obsolete packaging rules. Preserve renderer-independent contracts and Mir Lab entry points. | Check dependency graphs, preserved coordinates and all map consumers. | GPT-6.3 Astra High |
| M61t | Package Mir in standard builds | Simplify flags, CI, SDK linkage, checks and notices. Keep lab assets optional. | Inspect Android ABIs and iOS linkage, verify ordinary builds exclude lab media. | GPT-6.2 Astra High |
| M61u | Retain Mir Lab for diagnostics | Preserve offline scenes, shared split camera, replay, photos, LOD, clusters, dense datasets and diagnostics. Label actual configurations in each pane. | Verify independent surfaces, shared gestures and accurate backend labels. | GPT-6.2 Astra High |
| M61v | Verify the Mir migration | Run host regressions and compare matching workloads, memory, frame intervals and artifact sizes with the archived baseline. | Record device, simulator and unavailable measurements separately. | GPT-6.3 Astra High |
| M61w | Prepare the Mir acceptance candidate | Prepare local candidates and document recovery, rollback and pending acceptance. | Verify launch and map workflows. External distribution requires separate owner approval. | GPT-6.2 Astra High |

### Stage 6.5. Organize Mir and document the layer API

Organize native code by responsibility under `mir/native`. Mirror the relevant domains in `include/mir`, `src` and `tests` only where files exist. Keep private helpers next to their implementation. Group by domain first, then platform or backend where needed.

- `core` owns sessions, scheduling and the C boundary. `camera` owns plane transforms, viewport and motion. `cartography` owns geographic projections.
- `raster` owns tile planning, requests, decoding, caching and transitions. `geometry` owns paths, tracks and polygons. `markers` owns symbols, images, clustering, picking and motion.
- `graphics` owns shared rendering contracts, with `graphics/bgfx` and `graphics/direct` for implementations. `platform/android` and `platform/ios` own host bridges. `samples` owns probes and demonstration code.
- Keep existing public include paths usable through forwarding headers where needed. Preserve ABI symbols, namespaces, JNI names and cinterop imports during moves. Keep vendor code and generated files separate.

Design the API around ordered layers. A layer owns a collection and can expose a scoped custom marker composable. Photographs and stacks are marker artwork. Keep the plane API independent of map projections and Compose. Validate the design with a layered offline map, a live navigator and an image viewer before publishing signatures.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61x | Organize native domain sources | Move domain headers, implementations and corresponding tests. Update build paths and compatibility includes. | Compile existing C and C++ consumers, compare exported symbols and test discovery. | GPT-6.2 Astra High |
| M61y | Separate graphics and platform sources | Group shared graphics, bgfx, Direct, bridges, probes and samples. Update CMake, Gradle, scripts and linkage checks. | Verify host tests and Android and iOS linkage with unchanged backend behavior. | GPT-6.3 Astra High |
| M61z | Specify layer workflows with executable examples | Define ownership, stable IDs, ordering, declarative versus mutable state, disposal and interoperability through the three scenarios above. | Compile standalone examples and replay state changes without Bmaps dependencies. | GPT-6.3 Astra High |
| M61aa | Implement ordered layers and groups | Support raster, image, marker, path and polygon layers, group visibility, opacity and stable draw and hit order. Reserve vector tiles, text, heatmaps and custom drawing for their respective features. | Verify nested groups, removal, reorder, alpha and picking across renderers. | GPT-6.3 Astra High |
| M61ab | Update marker layers transactionally | Batch inserts, updates and removals. Support clustering exclusions, LOD overrides and stable selection. | Verify atomic failure and single-object edits in a 100,000-object layer without full replacement. | GPT-6.3 Astra High |
| M61ac | Expose declarative Compose layers | Add a map host and layer state. Support native, Compose and hybrid markers, scoped selected content, badges and callouts. | Verify identity, animation interruption and one hit owner through handoffs. | GPT-6.3 Astra High |
| M61ad | Publish the Mir API reference | Cover existing public Kotlin APIs with English KDoc, generate Dokka and check documentation coverage. Document public C and C++ contracts in English header comments. | Generate the reference and verify missing documentation is detected. | GPT-6.2 Astra High |
| M61ae | Ship the Mir developer guide and examples | Link a quick start, architecture, coordinates, camera, raster, layers, gestures, markers, clustering, animation, Compose, performance and troubleshooting from the README. Add a cookbook, standalone samples, API stability policy and links from relevant Mir Lab examples. | Compile examples, check links and run the standalone consumer checks. | GPT-6.2 Astra High |

Every new public Mir Kotlin declaration ships with English KDoc, including public members and properties. Document purpose, parameters, units, coordinate space, ownership, cancellation, errors, defaults and limits where applicable. Each public capability includes a regression test and a working example. Use compiled samples for guide snippets and distinguish stable and experimental APIs. Keep these requirements in force after Stage 6.5.

### Stage 6.6. Decouple Mir from its consumers

Use the same defaults in a checkout, a renamed composite and Bmaps. Keep a portable host profile, make the graphics distribution testable in an isolated local Maven repository and retain experimental drivers for diagnostics. Keep camera policy, package IO, application state and marker admission in Bmaps. Preserve the existing native surface when adopting public Compose APIs.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61af | Make Mir build profiles independent of consumer names | Default to mobile graphics and Compose. Keep a portable switch. | Check standalone, renamed composite, portable, headless and invalid profiles. | GPT-6.3 Astra High |
| M61ag | Package Mir graphics for independent consumers | Enable isolated local publication and exercise Compose and platform artifacts. | Check publication guards and consumer fixtures. Record any unrun linking separately. | GPT-6.3 Astra High |
| M61ah | Host Bmaps overlays through Mir Compose | Consume the library by coordinates and share presentation and marker ownership through public APIs. | Check ordering, identity and gesture ownership. | GPT-6.3 Astra High |
| M61ai | Move GPU frame preparation into Mir | Extract generic texture admission and frame packing. Preserve application policies. | Test upload budgets, texture identity and packing in Mir and the adapter. | GPT-6.3 Astra High |
| M61aj | Document independent Mir integration | Update consumer instructions, profile checks and limits. | Verify KDoc, examples, module ownership and focused regressions. | GPT-6.2 Astra High |

### Stage 6.7. Improve offline map interaction

Keep camera mathematics reusable in Mir. Bmaps owns user preferences, controls, object editing and package selection. Review camera and packaging first, then the integrated editor with Gemini Neon High. Verify on Honor and the iOS simulator before recording visual acceptance.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M61ak | Reach every map edge | Constrain the camera center independently of fit. | Rotated corner and pinch tests. | GPT-6.3 Astra High |
| M61al | Resist and settle beyond edges | Preserve tangential motion. | Interrupt and catch a return. | GPT-6.3 Astra High |
| M61am | Separate normal and Lab packages | Document Android and simulator commands. | Reject leaked Lab resources. | GPT-6.2 Astra |
| M61an | Persist rotation and marker style | Store independent settings. | Verify defaults and writes. | GPT-6.2 Astra |
| M61ao | Add compass and settings | Apply rotation only to ordinary offline viewing. | Verify shortest return to north. | GPT-6.3 Astra High |
| M61ap | Browse objects by category | Separate visibility, search and geometry filters. | Test view intersections and paging. | GPT-6.3 Astra High |
| M61aq | Enter exact positions | Use the saved CRS and coordinate format. | Test pasted pairs, range and coverage. | GPT-6.3 Astra High |
| M61ar | Add drawing controls | Measure and draw by tap or crosshair. | Check point count, length, area and history. | GPT-6.2 Astra |
| M61as | Forward held coordinates | Use the actual camera projection. | Test rotated and invalid positions. | GPT-6.3 Astra High |
| M61at | Add quick markers and history | Handle failure and undo for the matching ID. | Test stale undo and retry. | GPT-6.3 Astra High |
| M61au | Connect the viewer | Separate creation and browsing, confirm discard. | Check the nine approved interactions. | GPT-6.3 Astra High |

### Stage 7. Render vector maps

Start with typed MapLibre fill and line rules, source-layer selection, zoom intervals, attribute presence and equality filters, fixed colors, opacity and linear zoom stops for line width. Report unsupported rules by layer. JSON import and full style compatibility are outside this first subset. Keep vector inputs optional and reuse raster scheduling and budgets.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M75 | Decode MVT into bounded scene inputs | Parse PBF-encoded vector tiles. Reuse camera, coverage, scheduling and GPU resource budgets. Validate encoded geometry and enforce decode limits. | Host fixtures cover valid, malformed and oversized tiles. | GPT-6.2 Astra High |
| M76 | Tessellate vector geometry | Produce clipped, ordered draw batches. | Host checks cover polygon holes, joins and edges. Owner compares device images for fill, stroke, clipping and cross-tile continuity. | GPT-6.3 Astra High |
| M76a | Evaluate vector styles | Resolve filters, scale expressions and layer ordering. | Verify zoom boundaries and diagnostics for unsupported rules. | GPT-6.3 Astra High |
| M77 | Shape glyphs and manage vector atlases | Shape text and bound atlas lifetimes and uploads alongside raster resources. | Host checks verify shaped runs, atlas reuse and eviction. | GPT-6.3 Astra High |
| M78 | Place labels continuously across vector tiles | Resolve collisions across tile boundaries and preserve placement during camera motion. | Host replay verifies stable ordering and owner checks cross-tile label motion and budgets. | GPT-6.3 Astra High |
| M78a | Preserve cross-tile continuity | Reconcile shared edges and duplicate features across levels. | Replay pan, rotation and zoom without seams or disappearing labels. | GPT-6.3 Astra High |
| M78b | Open offline vector maps | Connect local vector tiles and packaged style resources. | Verify cold launch without network and bounded failure on missing assets. | GPT-6.2 Sol High |
| M78c | Combine vector and raster layers | Interleave imagery, vector features and labels. | Compare ordering, opacity and picking during gestures. | GPT-6.3 Astra High |

### Stage 7.1. Native vector rendering

Start with a saved vector area that can replay the same camera motion without network timing. OpenFreeMap is one recorded fixture. Select the rendering path by supported content and style capabilities. Preserve the existing tile path for comparison and fallback. Keep provider and package policy in Bmaps.

| ID | Commit subject | Check or exit evidence | Recommended model |
| --- | --- | --- | --- |
| M78l | Replay downloaded vector areas offline | Save, restore and reopen a real area with networking unavailable. | GPT-6.3 Astra High |
| M78m | Render dense contours in Mir | Compare holes, joins, clipping and peak memory with the fallback. | GPT-6.3 Astra High |
| M78n | Submit shaped glyph atlas pages | Verify reuse, eviction and bounded uploads on both platforms. | GPT-6.3 Astra High |
| M78o | Place road names along paths | Replay collisions, rotation and tile transitions. | GPT-6.3 Astra High |
| M78p | Style roads, buildings and places by zoom | Review neighborhood, city and country scales. | GPT-6.3 Astra High |
| M78q | Expose style and visibility controls | Exercise the public API from examples and Bmaps. | GPT-6.3 Astra High |
| M78r | Switch day and night themes in place | Preserve the source session and camera. | GPT-6.3 Astra High |
| M78s | Compare both quality modes in release | Replay identical gestures on Honor and check iOS simulator parity before owner acceptance. | GPT-6.3 Astra High |

### Stage 7.2. GPU vector maps

Each numbered step starts with regression tests and ends in a separate local commit. Use Gemini Neon High for the checkpoints below. GPT-6.3 Astra High evaluates findings and decides which changes to accept. Keep the existing bgfx abstraction, Direct experiments and Stage 7.1 CPU path available. Bmaps owns providers, palettes, package policy and diagnostics UI. Mir owns reusable geometry, GPU resources, styling and interaction. Preserve the existing public layer API and document additions in English with working examples.

#### 7.2.A. Validate the GPU path

| Step | Commit subject | Scope and exit evidence | Recommended model |
| --- | --- | --- | --- |
| 7.2.1 | Freeze offline vector replays | Record Stage 7.1 provenance, camera motion, quality modes and nearest-rank timing. Include small, dense, sparse and edge scenes. Separate historical samples from matched comparisons. | GPT-6.2 Sol High |
| 7.2.2 | Retain decoded tile geometry | Reuse the bounded MVT decoder. Keep feature identity, properties, layer extents and paths independent of styles, camera and graphics backend. Test malformed data, gzip, duplicate IDs and lifetime. | GPT-6.3 Astra High |
| 7.2.3 | Cache resident geometry | Separate source revision, tile, geometry and device generations. Bound staging, resident bytes and uploads. Exercise cancellation, fence retirement, eviction, low memory and context recovery. | GPT-6.3 Astra High |
| 7.2.4 | Draw GPU polygon batches | Submit reusable indexed fills through bgfx. Compare winding, holes, seams, clipping and antialiasing against 7.1 on Android and iOS. Reject unsupported tiles atomically. | GPT-6.3 Astra High |
| 7.2.5 | Draw GPU road batches | Expand strokes at display scale. Preserve casing order, width, joins and caps through zoom, rotation and tile boundaries. Check thick and degenerate lines. | GPT-6.3 Astra High |
| 7.2.6 | Replay continuous zoom and LOD | Add a Lab path selector and replay the same camera against both paths. Keep parents until children are ready, clip every grid to saved bounds and preserve picking. Record cold and warm runs, fallback counts and resource costs. | GPT-6.3 Astra High |

**Decision after 7.2.6.** Compare matched release builds on Honor and visual correctness on the iOS simulator. Keep 7.1 as the default until visual parity, bounded recovery and a measured benefit in sharpness, CPU time or upload traffic are demonstrated without unacceptable pacing or memory regressions. Record a retain, revise or promote decision before building 7.2.B on the candidate. Keep 7.1 selectable after promotion. Missing GPU timings or energy data stay unknown. At 60 Hz investigate 59–60 presentations/s, p95 ≤ 16.7 ms and longest interval ≤ 33.4 ms as targets. Treat 120 Hz as exploratory.

**7.2.A decision — retain 7.1.** Keep indexed rendering opt-in for evaluation. In an initial host probe the five saved inputs all needed CPU fallback at whole-tile and 2× child scale. The candidate also retains its CPU textures for immediate fallback. Continue improvements independently, with 7.2.B operating on the CPU path as well. Promotion requires matched mobile evidence and owner acceptance.

#### 7.2.B. Styling and interaction

| Step | Commit subject | Scope and exit evidence | Recommended model |
| --- | --- | --- | --- |
| 7.2.7 | Evaluate styles over feature properties | Add typed filters, zoom interpolation, ordered layers, visibility and animated theme changes. Recolor resident geometry without source reads or decoding. Test missing values and style invalidation. | GPT-6.3 Astra High |
| 7.2.8 | Place shaped text across tiles | Join compatible fragments, follow curves with bend limits and keep readable multilingual runs. Check priorities, density, fades, collisions, rotation and label stability during LOD changes. | GPT-6.3 Astra High |
| 7.2.9 | Display points of interest | Share bounded icon pages with category controls and label placement. Check missing icons, scale, overlap and recycling. | GPT-6.2 Astra High |
| 7.2.10 | Query displayed features | Add layer-filtered point queries, selection and highlighting. Return source attributes from the presented frame. Test holes, clipped edges, overlaps, stale frames and absent IDs. | GPT-6.3 Astra High |
| 7.2.11 | Integrate Bmaps and Mir Lab | Support online and saved maps, multiple palettes, categories and feature details. Add synchronized split views, path switching and available CPU, GPU, memory and pacing diagnostics in Lab. | GPT-6.2 Astra High |
| 7.2.12 | Verify both paths and document rollout | Repeat matched trials in both quality modes. Compare images and budgets, document API examples, recovery and known limits, then request owner acceptance. | GPT-6.3 Astra High |

**7.2.12 follow-up.** See [current evidence and rollout decision](../5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance). Keep the [overview measurements](../KNOWN_ISSUES.md#bm-13) separate from the device comparison. Require new matched evidence and owner approval before changing the default.

#### BM-13 architecture audit

See the [streaming tile API proposal](MIR_TILE_STREAMING.md) for the Kotlin contract, examples, lifetime and TS1–TS6 delivery tests.

Historical audit at `878c4ede`. See [BM-13](../KNOWN_ISSUES.md#bm-13) for the later fixed-camera measurements and [rollout status](../5_IMPLEMENTATION_PLAN.md#vector-rendering-and-acceptance) for the CPU decision.

| Boundary | Evidence at the audit revision | Proposed ownership |
| --- | --- | --- |
| Bmaps and Mir | The [composite](../3_MODULES.md#mir-composite-build) resolves Mir artifacts independently. Mir's Kotlin [RasterLayer](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/LayerNode.kt) accepts decoded placements. Bmaps [MirTileFrames](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt) still selects levels, schedules reads, groups pages and caches images. [MirZoomBlend](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirRenderer.kt) owns arrival fades in the adapter. | Mir should expose reusable demand, progressive coverage and texture transitions to a second Kotlin consumer. Bmaps chooses the initial camera, source, style, quality budget and application lifecycle. Keep package access, events, UI and credentials in Bmaps. Split the reusable parts of the adapters by behavior. |
| Plane and cartography | The [native planner](../../mir/native/include/mir/raster/tile_plan.hpp) takes [TileMatrix](../../mir/native/include/mir/cartography/cartography.hpp), which combines local image grids and geographic projection. The local factory already supports partial edge tiles. | Use level-local bounds, dimensions and explicit mappings between levels for planning. Keep XYZ, wrapping policy and projection in cartography. Preserve the existing factories and header paths. Require a local image example with no CRS, provider or geographic zoom assumptions. |
| Source and content | [Provider registration](../8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#ownership-and-composition) handles transport configuration. Online availability, area selection, estimates, executor checks and byte accounting still contain provider-specific decisions. [PackageLayer.isDownloadedVector](../../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/model/MapPackage.kt) also selects a decode profile through the provider ID. [DenseVectorImage](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/DenseVectorImage.kt) and VectorInspection assume particular layer and property names. Mir's [line](../../mir/native/src/vector/vector_api.cpp) and [point](../../mir/native/src/vector/offline_scene.cpp) name helpers read the literal `name`. | Resolve availability, request construction, offline permission, quotas and attribution per registration and style. Bind a versioned content profile to each source separately from transport. Supply paints, label keys, POI classification and inspection mappings as data. Mir evaluates supplied rules. Retain the current name key as a compatibility default. |

**Existing seams to reuse.**

- The [Kotlin byte source](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MirByteSource.kt) serves opaque keys. The [scene guide](../../mir/GUIDE.md#raster) leaves loading to the host. Adapt [Bmaps tile results](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/Tiles.kt) at the boundary. Preserve missing, failed and cancelled outcomes and keep authentication, throttling and retry decisions in Bmaps.
- [TileRequests](../../mir/README.md#tile-requests) already ranks uncovered, detail and prefetch work. Order equal priorities by distance to the viewport center before dispatch. Plan admission must also consider central demand before truncating. Complete reads on workers and validate the session stamp on the owner, including after cancellation or source replacement.
- [Tile fallback](../../mir/native/include/mir/raster/tile_fallback.hpp) uses canonical XYZ regions and level-52 coordinates. Retain it for compatible grids. For unrelated levels accept explicit spatial transforms or decline cross-level reuse. A plane image with no parent must still render. Never infer a parent by shifting an arbitrary level index.
- [TextureSlotCache](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TextureSlotCache.kt) already stages preview textures and resident outgoing draws. Keep one upload decision per frame. Respect the different straight-alpha scene and premultiplied GPU image contracts, including on partial edges.

**Separate transport, content and storage.** [OnlineTileSource](../../domain/providers/src/commonMain/kotlin/bes/max/bmaps/domain/providers/OnlineTileSource.kt) checks a concrete endpoint builder and marks basic vector responses as dense. [LocalOpenedPackage](../../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/repository/LocalOpenedPackage.kt) derives the byte limit and dense flag from the saved profile via `isDownloadedVector`. Identical MVT bytes alone do not identify their rendering contract.

- Keep lazy endpoint resolution, host checks, credentials, permissions and quotas in provider registrations. Have the constructor, estimator and executor consume the resolved capabilities. Preserve explicit denial for unverified sources and enforce [provider limits](../12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas) on initial requests, resume and writes.
- Describe format, supported dimensions, source levels, overzoom, decode bounds and field mappings separately. [VectorDetailSource](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/VectorDetailSource.kt) assumes XYZ and three extra levels. These are choices of the current adapter. A 512 px output is a constraint of the current dense renderer. Keep MVT and style evaluation outside plane scheduling. Use the same profile for native painting, Canvas fallback, inspection and labels.
- Preserve the [version 1 contract](../6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-content), [transfer checks](../19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset) and attribution. Retain the legacy source ID rule in v1 validation and resolve its meaning once for consumers. Providerless imports keep their own basic profile. Do not remove the ID, fabricate one or infer a new profile from the payload. Adding required profile semantics needs a new package version and old-reader rejection before enabling new downloaded vector variants. A saved map must resolve its profile offline without a live provider registration.

**Proposed delivery and checks.** The following workstreams share fixtures. BM-13 profiling and bounded renderer experiments can proceed without a format migration. Write focused failing tests for each implementation step, then commit that step with its documentation.

1. **Measure at fixed coverage.** Keep camera selection separate. Record queue, read, decompress, decode, paint, filter, upload and visible coverage on cold and warm runs. Evaluate center priority and reduced raster targets against the CPU reference. Compare thin lines, holes, seams, labels and palette transitions within the [existing budgets](../9_MAP_ENGINE.md#map-api-and-engine-limits).
2. **Prove plane independence.** Compile the proposed grid planner and fallback without cartography headers. Test a 1000 × 777 image with 256 × 128 tiles, partial edges, sparse levels and an explicit 3:1 mapping. Verify uncovered gaps, transparent coverage and clipping. Compare the [native pipeline](../../mir/README.md#raster-pipeline) with the adapter using recorded demand. Native planning can return a truncated prefix. Supply per-placement byte costs including previews, hysteresis, promotion headroom and the overview option before choosing a level. The 33 × 34 regression must cover the footprint, keep healthy neighbors and retry only failed reads.
3. **Prove provider neutrality.** Use two synthetic registrations with different row origins, static and dynamic endpoints, limits and MVT schemas. Test shared bytes through memory and a local test source with the same profile. Check `name` and `title:ru`, custom POI fields, picking, denied downloads and mismatched formats. Round-trip existing downloaded and providerless v1 fixtures offline. Require v1 to reject another downloaded vector ID. Test round-trip of a new required profile only under its approved format version.
4. **Transfer one behavior at a time.** Start with planning, then scheduling and coverage, then image preparation and transitions. Before each switch, assign demand and stale-result rejection to one scheduler. Bmaps owns transport concurrency and source close. Account for encoded parent slots, inspected geometry, decoded pages and GPU residency separately. Replace the old owner at cutover. Exercise simultaneous pan, revision change, cancellation and close with no late publication or double completion. Verify context recovery and idle shutdown.
5. **Preserve presentation behavior.** [TileTransition](../../mir/native/include/mir/raster/tile_transition.hpp) blends aligned CPU images. It cannot replace resident quad fades directly. Carry style revision and transition eligibility across the boundary instead of app palette and diagnostic flags. Verify no repeat upload, no flash at final arrival, one application of layer opacity and unchanged inspection and indexed paths. Require a standalone Kotlin example and Bmaps parity before retiring duplicate code, with public KDoc, C/C++ contracts, ABI checks and Android/iOS evidence.
6. **Keep persistent previews optional.** Measure generation time, storage and visual benefit first. Mir can generate and consume previews. The host chooses storage, quota, purge and background policy. Key entries by source identity and revision, profile, style, grid, address, sampling and renderer version. Never persist interrupted or failed pages. Missing or corrupt previews fall back to source data. Keep SQLite and OS schedulers out of the rendering core.

**Review scope.** Gemini Neon High and Claude Opus reviewed the proposal and selected source excerpts at `878c4ede`. The checks above remain proposed. This review does not satisfy the implementation checkpoint or mobile acceptance.

### Stage 7.3. Motion and tile streaming

Keep CPU as the default. Compare motion independently of tile availability. Mir owns reusable trajectories, scheduling and presentation. Bmaps owns input integration, application limits and network policy.

| Steps | Work | Evidence before proceeding |
| --- | --- | --- |
| 7.3.1–2 | Establish the [motion baseline](../../benchmarks/mir/README.md#honor-motion-baseline) and capture reproducible input | Separate nominal timing from actual events, record both directions and stationary release, then replay interruptions and pinch |
| 7.3.3–5 | Add Lab controls, compare current and nonlinear inertia, and tune release handling | Independent frame schedules, finger changes, tap interruption, bounds and owner comparison before changing defaults |
| 7.3.6–8 | Measure input to display, prioritize current and predicted coverage, then adapt preparation | Bound memory and work, cancel displaced reads and verify that already sharp content stays sharp |
| 7.3.9–11 | Replace coverage progressively, stabilize labels and integrate shared streaming | Exercise reversals, transparency, selection and raster and vector sources without competing schedulers |
| 7.3.12 | Repeat mobile trials and review rollout | Compare frame intervals, input latency, coverage and memory. Require owner acceptance |

#### Adaptive parallelism

The following steps refine 7.3.6–8. Keep the [shipping adapter](../9_MAP_ENGINE.md#tile-loading-and-transitions) and [independent stream](../../mir/README.md#streaming-tiles) distinct until the [TS6 parity gate](MIR_TILE_STREAMING.md#delivery-and-exit-tests). Neither adapter should enqueue the same demand twice.

**7.3.6.1. Queue audit at `ce1cadb8`.**

| Path | Admission and lifetime | Constraint on changes |
| --- | --- | --- |
| [Bmaps demand](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt) | One load plan consumes conflated camera changes and job-tagged completions. A retry delay occupies a request slot before acquiring a read permit. Refinement shares the semaphore and counts against capacity separately from visible demand. | Preserve viewport priority and job identity. Early removal on cancellation permits duplicate reads after A → B → A even though the semaphore still limits physical work. Fix this before collecting baselines. Refill on completion and limit increase. |
| [Bmaps preparation](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/TileSession.kt) | Source access, dense paint and raster validation run inside an outer read. Dense paint uses a process-wide dispatcher. Ordinary raster decode runs later in the outer task. Session close drains readers. | A per-pane limit must not multiply shared capacity. Keep source pacing and parent locks. Count inspection reuse separately. Never hold a CPU slot across I/O or wait for child work holding the same slot. |
| [Mir streaming](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileWork.kt) | Confined owner pumps bounded demand. Reads and paints have separate caps. Packing spends painter slots and scratch. A failed reservation can block the queue head or skip a cell until reconciliation. Cancellation releases reservations in worker completion. | Preserve `TileLimits`, drain and owner confinement. The [built-in MVT painter](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/MirTileSource.kt) reserves 128 MiB scratch per attempt. An eight-way target cannot override byte limits. |
| [Presentation](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TextureSlotCache.kt) | Preview choice, uploads and optional fallback share frame limits. Bmaps [profiling](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/metrics/MapPresentationProfiler.kt) separates submission, Compose and actual presentations. | Bound completed output awaiting upload. Never infer display time from a CPU completion or an uncorrelated presentation. |

**Admission rules after review.**

- The host owns one shared Mir budget per process. Each pane registers demand and unregisters on drain. Until TS6, the Bmaps adapter retains its queue. A permit gate supplies capacity to both adapters without duplicating their queues. Keep separate I/O and CPU reservations. Include basic mesh, raster decode, dense paint and assembly. Replace the fixed dispatcher only at cutover. [MBTiles](../../core/mbtiles/src/commonMain/kotlin/bes/max/bmaps/core/mbtiles/MbTiles.kt) already uses IO and a per-handle mutex.
- Keep cancelled addresses reserved through physical completion. Resume current demand on release, including a returning address. Separate retry timers from active slots. Cancel and join refinement on replacement. Scan a bounded waiting window for affordable work, preserve skipped demand, and reconsider blocked cells on budget change. Use fair rotation across views. Never raise a declared memory ceiling. Mir has no default `maxWorkingBytes`. Eight built-in MVT paints alone would reserve 1 GiB.
- Serialize coarse aggregate snapshots on one budget owner. Pass values to a pure C++ function, with explicit policy state owned by Kotlin. Stop ticks on idle, discard stale epochs and release ownership after the last pane drains. Bound awaiting-upload bytes by reserved headroom within the decoded budget. Keep frame upload limits independent.
- Start low for first coverage. On first useful completion allow a demand-bounded ramp before the regular feedback interval. Use a previously stable target for a short zoom burst. Treat observed peak eight as a device observation. Record CPU count and dispatcher configuration independently.

**Proposed delivery.** Mir owns reusable admission and a deterministic C++ policy. Kotlin applies the targets at dispatch. The host supplies source limits, lifecycle, power preferences and optional platform signals. Keep tuning internal until validated.

| Step | First checks and delivery |
| --- | --- |
| 7.3.6.2 | Track bounded queue, source and preparation measurements with monotonic time. Separate cancellation, retries, missing input and cache reuse. |
| 7.3.6.3 | Separate actual display, submission and upload pressure. Ignore idle intervals, stale generations and missing samples. |
| 7.3.7.1–3 | Add shared admission, live limit changes and raster/vector integration. Test shrink without cancelling useful work, starvation, pressure, close and multiple views. |
| 7.3.7.4 | Expose fixed and adaptive trials, effective limits and reasons in Lab. Preserve the fixed baseline for comparison. |
| 7.3.8.1–3 | Replay the controller with synthetic and recorded demand. Test first coverage, movement and rest with hysteresis. Increase only under sustained demand and measured benefit. |
| 7.3.8.4–5 | Apply hard memory, upload, thermal and power constraints before granting work. Handle unavailable platform signals and recovery without idle polling. |
| 7.3.8.6–7 | Compare fixed 2/4/8 and adaptive on matched scenes, test 10–15 minute sessions and iOS simulator functionality. Keep physical performance claims device-specific. |

Provisional gates per device are first paint within 10% of fixed two and batch and zoom times within 10% of the fastest stable fixed run. Also compare displayed coverage, frame gaps, input latency, peak memory, cancellation and image quality. Require idle shutdown. The [fixed trials](../../benchmarks/mir/README.md#cph2645-worker-comparison) used the pre-priority loader. Only 2 versus 4 held the outer limit fixed among the successive increases. Before tuning, record the post-fix instrumented commit and repeat there with CPU 2/4/8 crossed with outer 4/8, including saved maps and peak RSS. Count a run as stable only within host memory limits, without thermal throttling or regression in the fraction of active gaps over 1.5 refresh periods versus the shipping baseline. Use matched blocks, report quartiles and a 95% interval for paired differences. Inconclusive intervals keep the gate open. Use separate low-overhead presentation captures. iOS simulator checks cover functionality only. The owner approved the startup default separately. Defer disk persistence and further changes to defaults until acceptance.

### Stage 8. Extend map graphics

Expose effects through reusable layers with bounded resource use.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M78d | Render thematic overlays | Add heatmaps, gradient tracks and animated dashed routes. | Check color stops, clipping and animation cost. | GPT-6.2 Astra High |
| M78e | Compose styled layers | Add vector icons, masks, blending, shadows, glow and theme transitions. | Compare alpha edges and intermediate texture budgets. | GPT-6.3 Astra High |
| M78f | Add interactive comparison tools | Support a movable divider and magnifying lens. | Verify aligned cameras, sampling and gesture ownership. | GPT-6.2 Astra High |
| M78g | Shade elevation layers on the GPU | Update relief from elevation data and lighting parameters. | Check missing heights, tile edges and fallback output. | GPT-6.3 Astra High |

#### Thematic overlay sequence

Start M78d with the steps below. Use regression tests first and a separate commit per step. At each review request Opus High followed by Neon High. Evaluate their findings independently.

| Step | Scope | Evidence |
| --- | --- | --- |
| M78d.1 | Kotlin line geometry, per-vertex and per-edge channels, color stops and restyling | Sample missing data and discontinuities. Review API and numerical behavior. |
| M78d.2 | Native block traversal, breaks and clipping | Preserve source edge indices, fractions and distance across block boundaries. |
| M78d.3 | Solid strokes and antialiasing | Compare caps, joins, transparent seams and frame order. |
| M78d.4 | Gradient strokes | Compare pixels to the source sampler through clipping and camera motion. |
| M78d.5 | Attribute-aware simplification | Bound geometric and measurement error on long tracks. |
| M78d.6 | Selection | Review picking against presented geometry and stable source IDs. |
| M78d.7 | Dash phase and reveal | Measure geometry reuse across animated frames. |
| M78d.8 | Bmaps and Lab | Review synchronized measurements, frame cost and device evidence. |
| M78d.9 | Heatmaps after M78e intermediate targets | Check normalization, density and allocation limits. |

#### M78e. Layer composition

This is a design proposal. Keep effects opt-in. Preserve [layer ordering and inherited opacity](../../mir/GUIDE.md#layers). Today `LayerSnapshot` flattens groups, `SceneFrame` holds projected items and `GraphicsFrame` holds ordered quads. Bmaps builds quads directly. Neither flat list can reconstruct isolation boundaries.

**Public surface**

Prototype one optional composition value on `LayerGroup` with isolation implied by presence, composite opacity, an optional alpha mask and a blend mode. For example, the candidate call is `LayerGroup("routes", children, composition = LayerComposition(opacity = 0.5))`. A null composition preserves the existing path. Keep existing opacity as the inherited child multiplier. With two overlapping opaque children, inherited 0.5 yields 0.75 overlap alpha. Isolated composite opacity 0.5 yields 0.5 throughout.

At each isolated boundary apply the incoming ancestor multiplier and composite opacity once to the result. Inside, start with the node’s own inherited opacity. An ordinary parent at 0.5 around an isolated group at composite opacity 0.5 thus yields 0.25 for overlapping opaque children with unit local opacity. Recurse at nested boundaries. Hidden groups still validate all descendant IDs.

Use named shadow and glow settings only after the primitives have working examples. Avoid public render passes, shader handles and mutable resource graphs. Adding a parameter to the public data class changes its constructor and generated copy signature. Test already compiled callers and prefer a separate opt-in construction path if compatibility cannot be preserved. Bmaps owns theme choice, palettes and application controls.

**Frame preparation**

Validate the tree atomically and retain ordered group boundaries alongside projected content. Compile a common bounded plan from scene items or explicit groups of low-level draws. Preserve stable object IDs and paint order. Carry boundaries through `MirScene.frame` and `SceneTimeline.sample`. Compute bounds after projection, clustering and animated poses. Make `MirSceneCanvas` split runs at these boundaries and refuse isolation across independently composed custom markers until supported.

For the first low-level integration, isolate contiguous post-raster overlays only. Preserve membership through tile staging, preview substitution, outgoing coverage and vector insertion. Keep a parallel internal list of nested half-open ranges for `GraphicsFrame`. Validate that each range lies in the overlay suffix and reject crossing ranges. Remap ranges as part of staging and insertion, including empty groups. Never infer membership from quad equality or keep raw offsets into an unstaged frame. Reject unsupported ordering of native and Compose content before rendering. Keep the existing flat path for scenes without effects.

**Rendering**

Use a small CPU pixel reference for tests. Use bgfx on the existing graphics owner thread for production. Draw a group into transparent, tightly bounded premultiplied RGBA8, with its own local origin and clip. Expand for sampling and blur before intersecting with the visible output. Work in encoded sRGB to match Mir textures. Apply the mask to the flattened content, derive shadow or glow from its masked alpha, composite decoration behind content, then scale all components by composite opacity once. Start with source-over. For multiply and screen, use an explicit destination sample and separate output, including transparent destinations. Never sample an active attachment.

When a root blend needs destination pixels, draw the base into a sampleable pane-sized texture from the start. Alternate between distinct targets for successive blends, preserving untouched pixels outside each group. Present the final result once. Keep direct output for ordinary source-over scenes. Consider a fixed-function optimization only after transparent pixel parity tests. Separate recording from the coordinator’s final frame advance. Use one advance for the entire accepted submission. Respect backbuffer orientation and scissor conventions on each backend.

**Resources and failure**

Preflight checked dimensions, bytes, views, framebuffers, transient vertices, samplers and draw calls across all passes of the active submission. Keep the current primary-only restriction of the raster submission path. Do not treat paired panes as independent windows.

Use independent pane-local bounds and targets for the first paired implementation. Test a group crossing the split. Allocate auxiliary view IDs outside all reserved window and pane IDs. Use explicit view order and sequential draws within each view. Translate vertex coordinates, sampling and scissors by the same integer target origin, rounding fractional bounds outward. Keep indexed content outside isolated groups until its placement and scissor helpers accept that transform.

Reserve separate temporary targets without evicting visible tiles or borrowing the upload allowance. Charge retained, in-flight and retiring resources against the shared graphics budget. Pool by compatible format and extent within one device generation. Invalidate bindings on resize, detach and loss. Consult native capacity before staging and revalidate the reservation on the owner thread. Validate framebuffer handles and all allocations before issuing any draw. Test failure after transient allocation. Release reservations on every abort. Keep retired targets charged until backend completion or a documented safe reuse boundary, independent of the current raster upload counter reset at `bgfx::frame()`. Derive initial caps from device measurements.

As a lower bound, a 3000 × 1920 RGBA8 target costs 23,040,000 bytes. Two full targets require about 44 MiB before masks, alignment or retirement. Include these allocations in admission alongside uploaded textures. Test consecutive resizes with pending work. A fixed delay of one or more frames does not establish completion.

A rejected plan cannot present a partial group. Omit optional decoration first. Never drop a required mask. Report unsupported operations and allocation failure to the caller. Use an explicitly equivalent fallback or reject the update with the previous compatible frame and hit state intact. After surface or generation loss invalidate stale picks and request a replacement. A successful upload can change slot residency even when submission fails. Re-stage from immutable source data before retrying.

**Pixel contract**

Convert straight scene image samples to premultiplied form once. For source S and destination D, source-over is `S + D × (1 − Sa)` for all four components. Mask coverage scales all four source components. Compare per-pass RGBA8 results against the reference. Exercise half-byte ties explicitly. Measure differences from floating-point blending and specify tolerances before backend acceptance. Skip empty source-over groups before allocating targets. For multiply and screen, with straight colors s and d and blend function B, the output RGB is `Srgb × (1 − Da) + Drgb × (1 − Sa) + Sa × Da × B(s,d)`, where Srgb and Drgb denote premultiplied components. Use `B(s,d) = s × d` for multiply and `B(s,d) = s + d − s × d` for screen. Use zero for a straight color when its alpha is zero. Keep source-over alpha. Test hidden RGB at zero alpha and fractional coverage at pixel centers.

**Full-map transitions**

Before M78e.6 extend the overlay-only planner to complete staged map outputs, including indexed placement, marker expansion and scissoring. Share the existing 64 image slots and 8 MiB upload allowance across both themes. Render common overlays once above the transition. Drive both maps from the same camera, coverage and clock. Start only with compatible coverage. If a pair cannot fit, keep the current complete theme until a complete replacement is ready. Test progressive previews and outgoing fades near the slot limit. Keep a single interaction owner throughout.

**Interaction**

A mask is a local coverage source without independent selection. Evaluate coverage at the same transformed pixel for rendering and picking. Ignore transparent contributions and decorative halos. Retain the source ID through clipping and transitions. Bind hit data to the accepted frame and surface generation. Use the same mask transform and sampling rule in both paths. Start with CPU-readable alpha images to avoid GPU readback. Submission alone does not prove display time.

| Step | Deliverable | First tests and review evidence |
| --- | --- | --- |
| M78e.1 | Pixel reference and isolated groups | Overlap, nested opacity, zero alpha, ordering, identity bypass and rounding. Review group semantics before public API changes. |
| M78e.2 | Bounded pass planning and bgfx intermediate targets | Oversized bounds, view collisions, pending destruction, two panes, resize, context loss and failure before submission. Compare captures with the reference. |
| M78e.3 | Alpha masks and layer blends | Rotated fractional masks, transparent backdrops, chained blends over raster and indexed draws in single, split and paired views, picking and rejected frames. |
| M78e.4 | Vector icons | Reuse marker artwork, atlas residency and hit masks. Check density, tint, rotation and cache invalidation. |
| M78e.5 | Shadows and glow | Separable blur, bounded sampling margins, seam checks and deterministic degradation. |
| M78e.6 | Theme transitions | Interpolate two aligned premultiplied outputs with complementary weights. Check missing coverage, interrupted transitions, stable selection and peak memory. |
| M78e.7 | Standalone examples and Bmaps Lab | Compare unchanged scenes, CPU reference and bgfx, including sustained motion, memory pressure and recovery. Document support and fallback per backend. |
| M78e.8 | Dynamic GPU shadow and glow | Preserve masked alpha, offscreen contributions, picking and bounded retirement. |

Run Opus High followed by Neon High at design and critical implementation reviews. Start each step with failing tests. Follow M78e with M78d.9, then M78f and M78g. Reuse bounded targets for density accumulation and comparison only after validating their format, precision and lifetime requirements. Keep future depth attachments out of the 2D API.

### Stage 9. Explore perspective and terrain

Keep 3D optional. Preserve flat rendering and existing coordinates.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M78h | Introduce a perspective camera | Add pitch and screen-to-surface picking. | Verify zero-pitch parity and horizon limits. | GPT-6.3 Astra High |
| M78i | Drape raster layers over terrain | Build bounded DEM meshes and map imagery onto them. | Test adjacent resolution changes, missing elevations and seams. | GPT-6.3 Astra High |
| M78j | Render buildings and lighting | Extrude building footprints and evaluate shadows. | Check depth ordering and mobile resource budgets. | GPT-6.3 Astra High |
| M78k | Animate three-dimensional tracks | Display altitude profiles and support camera flyovers. | Replay missing heights, abrupt turns and interruption. | GPT-6.2 Astra High |

#### M78h. Perspective over a plane

Start with an opt-in Mir Lab view of a flat, textured plane. Keep the existing flat camera commands, C ABI and zero-pitch rendering path intact. Bmaps owns the UI, provider policy and conversion from geographic units. Mir owns projection, coverage geometry, clipping and surface queries.

**Camera.** Prototype a separate projection setting with pitch in degrees from the top-down view. Use a fixed vertical field of view of 45 degrees for the experiment. Keep the ground target at the viewport center. Preserve the horizontal scale through that target. Vertical distances there foreshorten with pitch. Derive camera distance from scale and viewport height. A single immutable frame snapshot binds the pose, projection, physical viewport and surface generation. A pitch or viewport change invalidates projected geometry and picking even if the flat pose stays unchanged.

**Interaction.** Transform world coordinates relative to the target using the split tile and fraction representation in double precision. Apply the existing clockwise map rotation before pitch and invert in reverse order. Require a positive viewport measured in physical pixels. Use absolute pixels from the top left for Kotlin surface queries. Preserve center-relative pixel offsets for native camera calls and gesture anchors. Resolve them against the matching viewport generation. Intersect the screen ray with the ground. Return no hit for parallel rays, points behind the eye or beyond the visible depth range. During a gesture, solve for the target that keeps the original ground hit under the new finger centroid. Negating a screen offset is valid only for the flat transform. Compute the new target by subtracting the new ground offset from the old hit. Solve simultaneous changes in one candidate state with the final scale, bearing, pitch, field of view and viewport. Discard the batch if any command fails.

**Frame identity.** Prefer the last confirmed presentation for picking. Where the host supports submission only, report that weaker guarantee explicitly. Keep the matching projection, viewport and hit geometry together. Ignore rejected frames and retire stale generations on resize or surface replacement. Follow the [frame confirmation contract](../../mir/GRAPHICS.md#frame-identity-and-confirmation).

**Coverage and drawing.** Try a 0–55 degree pitch range in Lab. At 55 degrees with a 45 degree vertical field of view, the top ray still points 12.5 degrees below the horizon. Keep this experimental range out of the public API. Scale near and far distances with camera distance. Use one finite depth interval for ground queries, footprint clipping and GPU clipping. Clip before enumerating tiles. For wrapping sources, retain unwrapped placements and deduplicate requests by canonical source key. Clip to the source extent on non-wrapping axes before narrowing to floats. Use local projected texel size for detail and prioritize coarse coverage before spending the existing shared budget on refinement. Retain source tile bounds and UVs for previous coverage, reproject them with the current snapshot and keep overlays in paint order. Draw coplanar opaque coverage from coarse to fine with depth testing and writes disabled. Preserve explicit layer order and avoid blending translucent parent and child coverage twice. Pass camera-relative geometry through bgfx with homogeneous clipping and perspective-correct texture interpolation. In Bmaps, replace the flat reprojection and first-quad width heuristic in `MirRenderer` for tilted frames. Compare source levels and coverage identities directly. Project marker anchors onto the map while keeping icons and HUD controls in screen pixels.

| Step | Scope | First failing checks |
| --- | --- | --- |
| M78h.1 | Native projection and ground intersection | Flat parity, independent tilted landmarks, rotations, extreme tile origins, horizon rejection and round trips. |
| M78h.2 | Snapshot and anchor commands | Combined pan, pinch, rotation and tilt, resize, rejected batches and stale frame selection. |
| M78h.3 | Visible footprint and retained coverage | Bounded requests near the horizon, partial arrivals, camera reversals and wrap crossings. |
| M78h.4 | bgfx plane and interaction | Checkerboard seams across triangle diagonals, clipping, marker alignment and taps after rejected frames. |
| M78h.5 | Mir Lab and acceptance | Compare zero pitch with the flat renderer and replay rapid zoom and tilt on Honor. Measure frame times, memory and coverage. Verify simulator correctness separately. |

Review projection and gesture contracts before exposing Kotlin or C entry points. Keep the M78k review for the complete 3D pipeline. M78i will need actual height samples for mesh vertices and ray intersections. M78g normal maps alone cannot recover absolute elevation.

#### Stage 9 field checks

Use an opt-in, locally prepared Lab scene. Keep provider data, geographic projection and GPX preparation in Bmaps. Mir receives a height grid, optional vertex shading and bounded triangle geometry. Keep synthetic examples available. No redistribution of local fixtures.

| Step | Scope | Check |
| --- | --- | --- |
| 9.1 | Decode Terrarium and illuminate one shared grid across raster tiles | Check pixel centres, edge continuity, missing heights, outliers and moving light |
| 9.2 | Triangulate real footprints, including courtyards, without interior walls | Check holes, winding, tile buffers and geometry limits |
| 9.3 | Place roofs and walls in the same metric frame as terrain | Check slopes and depth at multiple pitches |
| 9.4 | Project a GPX segment onto the terrain and follow it | Check gaps, scaling, interruption and replay |
| 9.5 | Verify the integrated scene on Honor and check the flat path | Record source and frame budgets, device observations and review findings |

Review the design before implementation and the cumulative changes after 9.4. Keep missing review evidence explicit.

### Stage 9.1. Rendering ownership and correctness

The preceding 9.1–9.5 numbers are local to the Stage 9 field checks. The following work addresses the [ownership audit](MIR_BOUNDARY_AUDIT.md). Follow [implementation status](../5_IMPLEMENTATION_PLAN.md#rendering-ownership-and-correctness) for evidence and outstanding acceptance.

| Step | Scope | Exit check |
| --- | --- | --- |
| 9.1.1 | Observe vector visibility | Separate placement input, metadata and frame assembly counts |
| 9.1.2 | Restore metadata | Revisit an evicted parent through one shared queue without blanking pixels |
| 9.1.3 | Admit symbols within budgets | Keep isolated landmarks eligible and preserve labels when an icon page cannot fit |
| 9.1.4 | Move submission ownership to the renderer | Reject stale surface detaches and preserve accepted projection across inspection changes |
| 9.1.5 | Reuse label placement | Check road joining, collisions, priorities and stationary arrivals without Bmaps |
| 9.1.6 | Share projection and geometry tests | Round trip rotated and tilted points and test submitted quad edges |
| 9.1.7 | Separate footprint geometry from styling | Verify courtyard area, slopes, thin strips and mesh budget |
| 9.1.8 | Evaluate [TS6](MIR_TILE_STREAMING.md#delivery-and-exit-tests) | Compare separate owners and keep the live adapter until all migration gates pass |
| 9.1.9 | Isolate verification | Run the Mir checks in an export and the Bmaps checks in the host |
| 9.1.10 | Recheck boundaries and regression suites | Record automated and physical observations separately |
| 9.1.11 | Detect indirect package cycles | Cover host sources, aliases and qualified references |
| 9.1.12 | Separate root contracts from integration | Keep model imports independent of the renderer |
| 9.1.13 | Separate camera and preparation options | Exercise tilt, history, inspection and palette changes |
| 9.1.14 | Separate tile, vector and metrics contracts | Keep measurements independent of payload implementations |
| 9.1.15 | Separate graphics primitives from overlay assembly | Reject all package cycles |
| 9.1.16 | Remove Lab requirements from normal presentation | Test tilt and canvas fallback without a preview |
| 9.1.17 | Exercise a second consumer | Run local floor-plan geometry and labels from published artifacts |
| 9.1.18 | Select a local Maven repository in Bmaps | Exclude the Mir source tree |
| 9.1.19 | Check isolated builds and ABI | Compare JVM and iOS baselines and Android bindings |
| 9.1.20 | Repeat the audit and regression checks | Separate automated, tablet and remaining acceptance evidence |

### Stage 10. Prepare independent Maven distribution (M79–M80)

Use the [M79.1 audit](MIR_DISTRIBUTION_AUDIT.md#m791-pre-release-audit) as the initial risk register, the [M80.4 audit](MIR_DISTRIBUTION_AUDIT.md#m804-post-release-audit) for risk disposition and [implementation status](../5_IMPLEMENTATION_PLAN.md#mir-distribution) for completed work. Keep Mir in its independent Gradle composite in Bmaps. A move remains an open, separately authorized decision. Keep bgfx as the supported mobile renderer, CPU vector painting as the default and Direct experimental in source builds.

**Proposed first release.** Aim for an explicitly scoped 0.x preview. A developer with a supported Gradle KMP project should add one Compose dependency to display and pick content, or use core alone without UI. Start with a plane in local units. Cartography adds projection and tile addressing. Keep provider, storage and application policy in Bmaps. Make the promised JVM subset safe on a machine without native libraries. Select a repository that permits anonymous reads, subject to the [rights and hosting decision](MIR_DISTRIBUTION_AUDIT.md#rights-and-repository-choice).

#### Order and review rules

Keep the agreed IDs in order with four changes to how work starts.

1. Check redistribution rights, hosting terms and namespace feasibility in M79.2. Settle the product scope before designing the API. M79.6 and M79.7 finish compliance and implement the chosen identity. Keep unresolved choices local.
2. Capture the old signatures and write external usage tests before M79.3. Design from the call sites, exercise the API through M79.4 and freeze the supported subset in M79.5. Work on examples alongside the API. M79.9 verifies the installation experience from scratch.
3. Rehearse Bmaps consumption and the complete regression matrix on the local candidate in M79.10. M80.2 and M80.3 repeat the checks through the published dependency graph. Public release is too late to discover a broken variant or renderer.
4. Keep [TS6](MIR_TILE_STREAMING.md#delivery-and-exit-tests) independent. Run differential traces before any scheduler transfer. Require a working standalone GPU consumer even if Bmaps still owns its existing queue. Do not start a second scheduler in the app.

Each row names the proposed commit, its completion evidence, model and reasoning effort. Start with failing checks, preserve existing tests unless the owner approves changes and update the owning documentation with each commit. When a row contains independently deliverable changes, assign subordinate IDs and commit them separately before closing the row. Keep implementation, automated evidence and owner acceptance distinct.

**Paired review** means Claude Opus High followed by Gemini Neon High. Start each in fresh context with the same revision, question, relevant sources and evidence. Withhold the first verdict from the second reviewer. Wait for completion, repair any missing input and repeat incomplete runs. Use GPT-6.3 Astra with Persistent reasoning to verify substantive findings against code and experiments, record disagreements and repeat review on material fixes. Include the cumulative changes since the prior checkpoint. Keep secrets and personal data out of review material.

#### M79. Prepare and accept a local candidate

| ID | Commit subject and scope | Completion evidence | Model and reasoning | Review point |
| --- | --- | --- | --- | --- |
| M79.1 | Audit Mir readiness for independent Maven distribution | Inspect both sides of the boundary, build an isolated repository, run external probes and rank verified blockers separately from hypotheses. Record reproducible failures and evidence limits. | GPT-6.3 Astra · Persistent | Paired review of source before prioritization. [Findings and adjudication](MIR_DISTRIBUTION_AUDIT.md#independent-reviews). |
| M79.2 | Define the Mir distribution architecture | Decide the preview scope, target and toolchain matrix, artifact graph, support tiers, ownership and fallback channel. Trace core and Compose resolution through every variant. Record rights and namespace prerequisites, the size cost of optional features and alternatives rejected. Establish pre-change API and performance baselines. | GPT-6.3 Astra · Persistent | Paired review before locking the architecture. Owner decides scope and any change to rights or hosting commitments. |
| M79.3 | Design the public Mir API around independent consumers | Compile plane and map clients against the proposed API. Cover camera, ordered layers, source identity, hit testing, typed failure, teardown and capability discovery. Classify existing entry points with migration examples. Inventory JNI, C and backend-only exposure. Verify English KDoc and public headers. | GPT-6.3 Astra · Persistent | Paired review of first-use examples before implementation and of the proposed API diff before migration. |
| M79.4 | Implement safe presentation and repair ownership boundaries | Complete the [architecture checks](#m794-architecture-checks) with independent and Bmaps consumers. Show matched images, input and recovery evidence. Keep one owner for each resource, demand queue and accepted frame. | GPT-6.3 Astra · Persistent | Paired review at the ownership design, after native lifetime changes and on integrated parity before freezing signatures. |
| M79.5 | Establish Mir versioning and compatibility checks | Define compatible patches, breaking 0.x increments, opt-ins, deprecation windows and upgrade guidance. Compare old source and compiled clients, all supported Kotlin targets, JNI descriptors, C layouts, symbols and wire versions. A deliberately mixed native pair fails safely. Record reviewed baselines. | GPT-6.3 Astra · Ultra | Paired review before baseline acceptance, including one incompatible change detected by each applicable check. |
| M79.6 | Verify redistribution rights and package Mir notices | Resolve distribution terms with the owner. Match a component and license inventory to actual linked objects, generated assets and source archives. Verify the notices and permission guidance available to AAR, KLIB, JVM and downstream app recipients. Block unresolved rights. | GPT-6.3 Astra · Ultra | Paired review of the inventory and packaged evidence. Owner confirms permissions. Any license change needs separate authorization. |
| M79.7 | Assign the Mir release coordinates and repository | Record authorized ownership evidence and channel eligibility. Update both catalogs, conventions, substitution and repository filtering consistently. A file repository rehearses the exact groups, versions, native dependencies and variant graph. Missing metadata, stale snapshots and conflicting sources fail the appropriate checks. | GPT-6.3 Astra · Persistent | Paired review before committing permanent names and after resolution tests. Account or namespace actions require separate owner permission. |
| M79.8 | Automate Mir signing and publication | Build once on pinned macOS from an isolated committed export. Produce a local bundle with source and API archives, metadata, checksums, signatures, dependency inventory and provenance manifest. Test the separate upload, validation and promotion workflow against a local service with disposable keys. Reject corruption, omitted variants and duplicate versions. Recover interrupted runs without rebuilding. | GPT-6.3 Astra · Persistent | Paired review of trust boundaries before automation and of the dry run before enabling any release path. |
| M79.9 | Prepare Mir installation guides and executable examples | Run the exact instructions in independent projects using only the staged artifacts. Show a pickable floor plan, image tiles and a map from local data. Verify recovery, visible output, compatibility, license guidance, migration, versioned Dokka and all links outside Bmaps. | GPT-6.3 Astra · High | Fresh first-time integration from the guide, then paired review of public claims and executable examples. |
| M79.10 | Rehearse the Mir release and record acceptance | Apply the [candidate matrix](#candidate-and-release-verification) with substitution disabled. Review every audit finding against the actual scope. Record the commit, version, destination, manifest digest, outstanding limits and [owner decision](../5_IMPLEMENTATION_PLAN.md#m7910-local-decision). No external upload. | GPT-6.3 Astra · Persistent | Paired review of the exact candidate and failures before sign-off. Owner acceptance here grants no publication authority. |
| M79.11 | Stabilize the preview before upload | Verify shared sanitizer injection, native payloads across export paths, Android host identity and recorded failure recovery. Carry Mir notices into both local Bmaps packages and compare them to the resolved artifacts. Keep the iOS 16 runtime decision separate. Repeat regression and check the API baseline. | GPT-6.3 Astra · Persistent | Paired review of fixes and acceptance evidence. Any upload still requires owner permission. |

#### M79.4 architecture checks

* **Target capabilities.** Exercise each supported entry point on a clean JVM and with host JNI. Keep optional native functions out of unsupported paths. Preserve the Kotlin-only plane and the transitive mobile runtime.
* **Mobile host.** Share typed startup, presentation, recovery and release through Mir. Provide a default Compose host and a lower-level presenter. Test competing leases, same-size surface replacement, stale detach, failed stop, context loss, an empty styled frame and reattachment. Keep UI policy and navigation in Bmaps.
* **Streaming.** Negotiate cache and upload limits. Check source reconstruction, replacement during work, worker cancellation, borrow completion, presenter termination and drained readers. Verify camera-only recomposition preserves work. Check that clipped geometry, labels and hit targets match the accepted frame.
* **Application boundary.** Adapt Bmaps to the shared host. Separate package compatibility from visual style. Verify fixture imports and avoid duplicating geometry or implicit status constants. Use the [ownership comparisons](MIR_DISTRIBUTION_AUDIT.md#ownership-after-stage-91) to decide which remaining algorithms can move safely.

#### Candidate and release verification

Run the same matrix against the local candidate and the pinned public version. Compare with the composite at the same Mir revision. Record commands, environments, counts, skips and artifact hashes. Keep unavailable evidence explicit.

| Surface | Required evidence |
| --- | --- |
| Producer and registry | Isolated build with verified inputs. Check every coordinate, POM, Gradle module, redirect, archive, classifier, signature, checksum and notice. Resolve with an empty dependency cache and no source tree or Maven Local fallback. Test minimum and current supported toolchains. |
| Library and consumers | Standalone CTest, sanitizer, Kotlin, JNI, Compose, ABI and sample checks. Run Kotlin-only and Compose clients without Bmaps build logic, test support or publisher catalog. Verify documented failure states and public dependency versions. |
| Android and Apple | Validate every shipped ABI, API floor, R8, final symbols, native coexistence and 16 KB ELF, ZIP and runtime behavior. Launch an optimized Android client and exercise automatic Vulkan/GLES recovery. Link both Apple ARM64 targets, inspect release dependencies and run the Metal consumer on the iOS simulator. Keep physical iOS timings unavailable. |
| Bmaps and performance | Run the full applicable regression suites and both mobile hosts. Compare debug and optimized output, gestures, offline packages, labels, picking, recovery and repeated navigation. Record matched [visual and performance evidence](#verification-and-decision-criteria) for the advertised scope. Report residual M56 work separately. |

Block M80 on open P0s, uncovered supported P1 paths, unknown redistribution rights, incomplete target evidence or unexplained regressions. Track deferred work with its affected feature and a reproducible check.

Preserve the [local publisher](../../mir/build-logic/src/main/kotlin/mir.local-publishing.gradle.kts) restrictions. A separate protected workflow accepts only reviewed commits and immutable candidate inputs. Restrict signing and deployment credentials to their own jobs. Verify that PRs, logs, caches and failure artifacts cannot expose them. Production signing with protected credentials requires separate authorization. Verify the final signed bundle and record its digest before requesting upload. Any byte change invalidates prior bundle approval.

#### M80. Deliver and verify the approved version

| ID | Commit subject and scope | Completion evidence | Model and reasoning | Review point |
| --- | --- | --- | --- | --- |
| M80.1 | Record the authorized Mir publication | Obtain explicit authorization for the exact destination, version, revision and signed bundle digest before any remote validation or upload. Validate and promote the same bytes under the approved scope. Record deployment identity and verify anonymous retrieval, hashes, signatures and all variants after propagation. | GPT-6.3 Astra · Persistent | Paired review before upload. Check validation results and owner authority before promotion. Stop on any mismatch. |
| M80.2 | Connect Bmaps to the pinned Mir release | Add published consumption alongside composite and local file modes. Preserve the pre-migration default until M80.3. Resolve only the pinned group and versions from the approved channel. Build both hosts without the Mir checkout. Close [BM-14](../KNOWN_ISSUES.md#bm-14) with automatic iOS resource delivery and final archive checks on both platforms. Prove missing variants cannot fall back to source or a stale repository. Verify switchback. | GPT-6.3 Astra · Ultra | Paired review of repository isolation, resolved graphs and host linkage before wider regression. |
| M80.3 | Record full regression against published Mir | Repeat the candidate matrix using anonymous public resolution. Compare provenance, behavior, images and measurements with M79.10. Account for all skipped or failed tests and retest fixes. After acceptance, switch ordinary Bmaps builds to the published release by default and keep explicit composite integration coverage. Verify rollback. | GPT-6.3 Astra · Ultra | Paired review of deltas and missing evidence before acceptance. Owner reviews mobile results and exceptions. |
| M80.4 | Reaudit Mir independence after release | Recheck dependencies both ways, sole ownership, non-map reuse, API compatibility, upgrade and rollback using a clean third-party setup. Close the risk register with evidence and owners for deferred items. Record a separate recommendation on source hosting. | GPT-6.3 Astra · Persistent | Paired review of the cumulative stage and remaining risks. Owner decides acceptance and any later repository move. |

Keep validation uploads, account and token actions, publication, pushes, PRs and repository moves within their separately authorized scope. Keep PR verification free of release credentials. Never overwrite published bytes. On failure, stop adoption, restore a known good pin or the composite, and prepare a new version through the same checks.

### Stage 11. Reassess Direct graphics (conditional)

Apply the M61.1 criteria to a representative workload before resuming M62. If the evidence remains insufficient, retain bgfx and leave these steps deferred.

| ID | Commit subject | Scope | Check or exit evidence | Recommended model |
| --- | --- | --- | --- | --- |
| M62 | Render the reference scene with direct EGL and GLES | Own context, window surface, shaders, basic uploads and presentation for GLES 3.0. | Owner presents the grid on API 29 and verifies clean teardown. | GPT-6.2 Astra High |
| M63 | Match direct GLES raster and geometry output | Implement GLES frame batches, sampling, layer blending, clipping and geometry. | Owner compares GLES captures to the oracle and bgfx reference. | GPT-6.2 Astra High |
| M64 | Recover concurrent direct GLES surfaces | Separate surface retirement from shared context loss and rebuild affected resources from scene state. | Host faults cover context generations. Owner verifies two surfaces and injected context loss. | GPT-6.3 Astra High |
| M65 | Fall back from direct Vulkan to GLES on Android | Pre-probe Vulkan and validate initialization. Route recoverable startup failures and exhausted device retries to GLES in the same package. Preserve logical scenes. | Host tests cover retry bounds and terminal errors. Owner verifies automatic and forced paths from one APK on API 29 and later. | GPT-6.3 Astra High |
| M66 | Render the reference scene with direct Metal | Own drawable acquisition, shader pipeline, basic uploads and command submission for one iOS surface. | Owner presents the grid and verifies clean teardown. | GPT-6.2 Astra High |
| M67 | Match direct Metal raster and geometry output | Implement Metal frame batches, sampling, layer blending, clipping and geometry. | Owner compares Metal captures to the oracle and bgfx reference. | GPT-6.2 Astra High |
| M68 | Recover concurrent direct Metal surfaces | Coordinate drawable recreation and bounded device and resource reconstruction across attached views. | Host faults cover stale submissions. Owner verifies two surfaces, resume and injected recovery. | GPT-6.3 Astra High |
| M69 | Package isolated release graphics variants | Produce matched bgfx-only and direct-only release artifacts. Include Vulkan and GLES together in each Android variant, Metal on iOS and both implementations in comparison builds. Require 16 KB ELF load-segment alignment for every packaged native dependency, 16 KB ZIP alignment of uncompressed APK libraries and page-size-independent runtime behavior. [Android 16 KB compatibility](https://developer.android.com/guide/practices/page-sizes) | Host artifact checks verify ELF and APK alignment across ABIs. Owner inspects sizes and verifies runtime page-size behavior, variant launch and backend selection in a 16 KB Android environment. | GPT-6.2 Sol High |
| M70 | Verify direct backend parity with bgfx | Replay raster, geometry, multiple surfaces, overlays and fault cases against the pinned bgfx reference on each corresponding backend. | Host checks verify shared frame semantics. Owner records parity for each backend and verifies the direct acceptance checks from M56. | GPT-6.2 Astra High |
| M71 | Compare direct graphics with bgfx | Run identical workloads on isolated release artifacts from M69 against M05. Retain bgfx in comparison builds and use actual presentation timestamps. Report timing distributions, latency, drift, CPU/GPU peaks, power, size, recovery and maintenance costs by backend. | Owner records builds, devices, traces, images and pass or fail against frozen budgets. | GPT-6.3 Astra High |
| M72 | Record the Bmaps production migration decision | Decide whether to migrate after direct parity in M70 and the release comparison in M71. Record backend defaults, supported devices, rollout and rollback criteria, or defer with measured reasons. | Owner explicitly accepts the decision and supporting evidence. | GPT-6.3 Astra High |
| M73 | Apply the approved Bmaps renderer selection | Change defaults only if M72 approves a migration. Exercise rollback to bgfx and keep the tested recovery path available in production. If deferred, record the retained default in the renderer selection tests. | Host selection tests pass and owner verifies defaults and rollback on Android and iOS. | GPT-6.2 Sol High |
| M74 | Verify renderer selection through release candidates | Verify normal startup, fallback and restart behavior with the approved selection in release-equivalent builds. | Owner records device acceptance against the approved rollout criteria, with any rollout blockers still open. | GPT-6.2 Sol Medium |

## Implementation reviews

At each checkpoint, an independent review with fresh context is recommended. Review the cumulative diff covering all commits since the preceding checkpoint, starting at M01 for the first review. These checkpoints add no delivery commits. For [adaptive parallelism](#adaptive-parallelism), use Gemini Neon High and Claude Opus independently after 7.3.6.1 (ownership), 7.3.7.3 (cancellation and resources), 7.3.8.1 (controller stability) and 7.3.8.7 (acceptance).

Record missing required evidence as pending and keep the gate open. Resolve review findings or obtain explicit acceptance under the plan’s [exception policy](#verification-and-decision-criteria). Owner evidence and approval requirements still apply.

| Scope | After | What to inspect | Evidence or blocker |
| --- | --- | --- | --- |
| M01–M05 | M05 | Verify standalone isolation, deterministic fixtures, a reproducible baseline and owner-approved frozen budgets. | Block comparisons until all required evidence is complete. |
| M06–M09 | M09 | Review native ownership, the C ABI, the Kotlin API, cancellation and exception boundaries. | Require lifecycle and ABI tests. |
| M10–M15 | M15 | Review precision, camera snapshots, bindings, deployment floors and surface selection. | Block on ownership defects or unproven synchronization. |
| M16–M17 | M17 | Verify both sample integrations, API 29, 16 KB compatibility and iOS ownership. | Require owner launch evidence. |
| M18–M19 | M19 | Review pinned dependencies and bgfx feasibility. | Stop on unexplained lifecycle failures or unsafe restart behavior. |
| M20–M25 | M25 | Review shader reproducibility, coordinator ownership, backend selection and concurrent surfaces. | Require isolated-view tests and device captures. |
| M26 | M26 | Audit recovery, fatal breadcrumbs, crash attribution and retry bounds. | Block false attribution, stale submissions and restart loops. |
| M27–M28 | M28 | Review actual presentation timing, overlay drift, fallback and graphics readiness. | Require owner acceptance or documented permitted exceptions. |
| S1–S4 | S4 | Review revision decoding, clock alignment and cross-platform controls. | Reject inferred presentation times and missing marker pairs counted as agreement. |
| S5–S9 | S9 | Review animation interruption, photo stacks, texture ownership and live UI transitions. | Check hit targets, anchor drift, focus continuity and bounded uploads. |
| S10–S11 | S11 | Review density results, API tradeoffs and M28 evidence. | Require owner acceptance or approved exceptions before Stage 4. |
| M29–M35 | M35 | Review cartography, animation, scheduling, decoding and resource accounting. | Block overflow, starvation, stale delivery or unbounded memory. |
| M36–M40 | M40 | Review coverage substitution, compositing, filtering and transitions against the CPU oracle and GPU captures. | Block unexplained visual or budget failures. |
| M41a–M41d | M41d | Review snapshot ownership, clip and pick parity, cancellation and upload budgets. | Reject delayed GPU release races and pose-only uploads. |
| M41e–M41h | M41h | Review fan reversal, live handoff, keyboard and accessibility focus and physical timings. | Require measured device evidence for the proposed API. |
| M42–M44 | M44 | Review geometry correctness, marker clipping and texture reuse, picking, stress results and independent publication. | Require clean consumers without composite substitution. |
| M45–M48 | M48 | Audit legacy size-limit isolation and clustering precision. | Require unchanged MapComposeMP behavior and extreme-coordinate regression tests. |
| M49–M53 | M53 | Review experimental integration, source lifetimes, viewport retention, interactions and package-free activity review. | Block session leaks or policy leakage. |
| M54–M56 | M56 | Audit feature parity and sustained bgfx stability. | Require owner sign-off and a reproducer, impact and direct acceptance check for every exception. |
| M56a–M56f | M56f | Audit build isolation, offline provenance, renderer switching and synchronized poses. | Require one Mir host, common coverage and no feedback cycle. |
| M56g–M56k | M56k | Review animation continuity, image residency, static snapshots and handoff. | Require single ownership and bounded memory. |
| M56l–M56p | M56p | Audit parity, clustering, editor safety and stress controls. | Verify accurate counts and no silent workload changes. |
| M56q–M56u | M56u, before upload | Verify gesture replays, artifact identity, archive validation and distribution scope. | Block upload on unsafe user-data handling, missing rights, signing or incorrect app identity. |
| M56v | M56v | Review recorded TestFlight processing and unresolved parity gaps. | Keep M56 and physical iOS acceptance independent of delivery. |
| M56w–M56aa | M56aa | Review timestamp provenance, native ownership, cluster invariants and animation continuity. | Reject sampled catalogs and synthetic presentation measurements. |
| M56ab–M56af | M56af | Review live exclusion, gesture arbitration, workloads and raster evidence. | Reject stale cluster taps, hidden omissions and incomparable timings. |
| M56ag–M56ak | M56ah and M56ak | Review viewer isolation, physical evidence, distribution and M05 decisions. | Preserve installed data and require owner acceptance. |
| M57–M58 | M58 | Review process-wide backend selection, shader reflection and binding consistency. | Block ambiguous ownership or incompatible resource layouts. |
| M59–M61 | M61 | Review direct Vulkan synchronization, swapchains and device reconstruction. | Require validation, reference captures and concurrent failure injection. |
| M61.1 | M61.1 | Check backend identity, equivalent workloads, measured evidence and maintenance cost. | Continue only with a demonstrated benefit or a blocking bgfx limitation. |
| M61a–M61d | M61d | Review raster ownership, cancellation and camera transforms. | Compare both adapters under interrupted multi-touch gestures. |
| M61e–M61h | M61h | Review editing, saved objects, navigation and rollback. | Require state preservation and explicit parity gaps. |
| M61i–M61l | M61l | Review profiling, admission limits and idle behavior. | Compare equivalent workloads without reducing fidelity. |
| M61m–M61o | M61o | Review API independence, animation clocks and hybrid ownership. | Require standalone use and stable interaction during transitions. |
| M61p–M61r | M61r | Review parity and recovery before adapter removal. | Require bounded recovery without losing user state. |
| M61s–M61w | M61w | Review dependency removal, packaging and retained lab workflows. | Separate local regression results from owner acceptance. |
| M61x–M61y | M61y | Review native ownership and build paths. | Check ABI, consumer imports and test inventory. |
| M61z–M61ac | M61ac | Review layer ergonomics, ordering, updates and interaction. | Require three independent examples and a 100,000-marker edit. |
| M61ad–M61ae | M61ae | Review English KDoc coverage, generated reference and guide. | Require compilable samples and checked links. |
| M61af–M61aj | M61aj | Review portable and graphics consumption, public APIs and the application boundary with Gemini, then Claude after fixes. | Check delivery guards, host tests, interaction ownership and integration evidence. |
| M75–M78 | M78 | Review bounded MVT decoding, tessellation, glyph atlases and label continuity. | Require malformed fixtures, replay and device evidence. |
| M78a–M78c | M78c | Review offline and hybrid vector maps. | Require cross-tile continuity and offline replay. |
| M78l–M78m | M78m | Review the offline baseline, bounded geometry and fallback. | Require offline replay and resource evidence. |
| M78n–M78o | M78o | Review glyph lifetime and label continuity. | Require collision replays across boundaries. |
| M78p–M78s | M78s | Review style API, themes and pacing. | Require comparable device measurements and visual acceptance. |
| 7.2.1–7.2.2 | 7.2.2 | Review replay reproducibility and geometry ownership. | Require deterministic fixtures, identity checks and memory limits. |
| 7.2.3–7.2.4 | 7.2.4 | Audit GPU lifetime, clipping and polygon parity. | Require recovery tests and matched images. |
| 7.2.5–7.2.6 | 7.2.6 | Review strokes, LOD and measured tradeoffs. | Record the 7.2.A decision with device evidence. |
| 7.2.7–7.2.8 | 7.2.8 | Review style invalidation and shaped text continuity. | Require recolor and boundary replays. |
| 7.2.9–7.2.10 | 7.2.10 | Review icon budgets and picking against displayed content. | Require overlap, attribute and stale-frame tests. |
| 7.2.11–7.2.12 | 7.2.12 | Review integration, fallback and performance evidence. | Require matched release runs, simulator parity and owner acceptance. |
| M78d–M78g | M78g | Review visual effects and GPU resource budgets. | Require deterministic images and fallback tests. |
| M78h–M78k | M78k | Review perspective, terrain and depth. | Preserve 2D parity and bounded memory. |
| M79.1–M79.11 | [Preparation checkpoints](#m79-prepare-and-accept-a-local-candidate) | Apply the [paired review sequence](#order-and-review-rules). | Require local candidate acceptance before seeking publication authorization. |
| M80.1–M80.4 | [Delivery checkpoints](#m80-deliver-and-verify-the-approved-version) | Check publication authority, artifact identity and pinned consumption. | Block adoption on missing evidence or regressions. |
| M62–M65 | M65 | Review direct GLES parity, context recovery and Vulkan fallback. | Require bounded retries and preserved scenes from one APK. |
| M66–M68 | M68 | Review direct Metal resource lifetimes, drawable handling and reconstruction. | Require parity captures and concurrent recovery evidence. |
| M69 | M69 | Audit release isolation, native dependencies, ABI packaging and 16 KB ELF, ZIP and runtime compatibility. | Block contaminated comparison artifacts. |
| M70–M71 | M71, before M72 | Independently verify direct parity, M56 exception closure and matched release measurements against M05. | Block migration approval on insufficient evidence. |
| M72–M74 | M74 | Review the owner decision, production defaults, rollback and release-candidate acceptance. | Keep rollout blocked on unresolved failures. |

## Verification and decision criteria

Agents run the smallest relevant host-only tests and record exact commands and results. Host tests cover transforms, camera trajectories, scheduling, cache eviction, layer composition, cancellation and injected backend failures. Use deterministic reference images with documented tolerances. Include loss and recreation while uploads are pending.

Local app builds, APK assembly, framework linking, app launches and device, emulator or simulator runs belong to the user under the [verification policy](../../AGENTS.md#verification-policy). Compare the same inputs, viewport, density, refresh rate, build mode and thermal conditions. Use actual presentation timestamps from platform or external instrumentation, with the source and clock alignment recorded. Include Android API 29, multiple GPU families, forced GLES on a Vulkan-capable phone and iOS. Record results separately for each backend.

| Measure | Initial target or decision |
| --- | --- |
| Frame pacing | Report p50/p95/p99, missed presentation deadlines and longest stall. Compare against 16.67 ms at 60 Hz and 8.33 ms at 120 Hz where supported. |
| Responsiveness | Measure input-to-display latency and pixel drift at the frozen pan, zoom and rotation velocities separately from FPS. Compare with the baseline under load. |
| Visual correctness | No visible grid seams, invalid blank substitutions, opacity jumps or camera discontinuities in repeatable fixtures. |
| Resources | Report peak CPU/GPU bytes, upload volume, package size per ABI and sustained power. Verify idle rendering stops and repeated open/close cycles stabilize. |
| Recovery | Verify backend selection, bounded retries, no stale frames and preserved logical state after recoverable loss. |

M05 freezes the numerical thresholds and workloads before measured Mir comparisons. Keep the same thresholds for the bgfx stability gate, direct parity and production decision. Apply owner-approved bgfx exceptions to reference evidence and keep the frozen budgets for direct acceptance. Record unsupported baseline scenarios explicitly and give them fixture-based acceptance criteria. These checks describe future evidence.

## Temporary decision log

Record a defect here only when its resolution affects later design choices or prevents a serious regression. Keep one short entry per decision and update it in place. At the end of Mir development, move any lasting constraints into the relevant contracts and delete this log or reduce it to the essential rationale.

| Step | Failure | Decision |
| --- | --- | --- |
| M09–M14 | Reusing a source instance could make an old read appear current. | Give each registration a fresh identity. Recheck it after suspension and drain cancelled reads before releasing resources. |
| M11–M14 | Tiny negative offsets could round the fractional tile coordinate to 1 and invalidate an entire camera batch. | Normalize the computed fraction to 0 in the next tile in the core and both bindings. Keep rejecting invalid caller-supplied fractions. |
| M15 | The native marker and Compose overlay drifted apart during motion. | Provisionally use SurfaceView and transaction-backed CAMetalLayer. Both iOS modes exceeded the drift limit. Repeat [the comparison](../../mir/MOBILE.md#provisional-observations) on physical devices with bgfx at M27. |
| M16–M17 | A placeholder could hide the first marker, and resize could replay coordinates from the previous viewport. | Draw interactive frames from the current attachment’s projection. Skip submission until that projection exists. |
| M19 | Metal aborted while setting the layer pixel format when a default swapchain replaced the initialized descriptor. | Derive all window descriptors from bgfx initialization defaults. Preserve explicit color and depth formats during replacement and secondary attachment. |
| M19 | The Android debug probe aborted before callback registration. Release builds hid the invalid renderFrame call. | Select single-threaded bgfx at compile time only. Run host lifecycle checks in Debug and Release. |
| M25 | Vulkan on Honor rejected the requested BGRA8 on primary resize after negotiating a different format at startup. | Preserve explicit formats when creating a swapchain. On primary reset only, inherit the active color and depth formats from bgfx. |
| M25 | Recreating a Compose AndroidView could leave a reattached pane black until another layout change on Honor. | Keep the SurfaceView in the layout and toggle visibility. Verify loss and return through surface callbacks and captured pixels. |
| M26 | An equal-size Metal layer replacement could report success after a failed stop. | Retain the old layer, invalidate its generation and block both replacement and resize until teardown succeeds. |
| M27 | A transaction-backed Metal layer showed a white pane despite successful acquisitions in the moving sample. | Present transaction drawables directly after command buffer scheduling. Keep the adaptation confined to the generated iOS build and verify captured pixels. |
| M27 | Android Compose frame time sometimes followed the measured submission return by about 10 ms. | Timestamp synthetic input with the monotonic clock at the callback and pair only verified display timestamps. |
| M27 | Vulkan drift on Honor reached 35.45 px during combined motion. | Limit Vulkan to one frame in flight. Pan improved in the short replay, but a 17.63 px outlier still exceeds the limit. Keep acceptance open. |
| M28 | Resizing a GLES surface could carry a previous display confirmation into the new generation. | Clear pending EGL timing and local confirmation together. Keep the durable presentation history for the renderer attempt. |
| M28 | The Android motion sample bypassed failure classification and could close permanently on a stale frame. | Route motion through the same owner check and failure policy as other samples. Retire stale work, exhaust terminal failures and report persistence failure once. |
| S4 | A fixed one-sample delay could make Compose lead or lag and added about 17 ms to median GLES latency. | Keep map-attached artwork in the map submission. Measure live UI independently. Verify the actual pin tip separately from the calibration ring. |
| S10 | Sequential access to 20,000 distinct visible images evicted every entry before reuse in a 4,096-image cache. | Bound per-frame work as well as total memory. Prioritize visible residents and use placeholders under pressure. |
| M35 | The nearest sparse level could miss the viewport, and stale decode jobs could retain slots. | Descend through available coverage under one work limit, discard retired jobs and bound peak decode scratch before allocating. |
| M40 | Filling the GPU budget prevented replacement with different texture dimensions. | Retire individual slots and keep their bytes charged until the frame drains before retrying. |
| M41c | A visible low-priority image could keep the only decode slot or renew its GPU pin indefinitely. | Cancel displaced jobs and stop sampling every victim required for a pending replacement together. Otherwise two textures can keep renewing alternate fences. |
| M41h | Rebuilding the residency queue for 10,000 unchanged images exceeded the 60 Hz frame budget on Honor. | Reuse a fully resident ordered list within the slot limit. Renew every submission pin and invalidate before replacement or generation retirement. |
| M53 | A navigation transition can attach two map hosts before the first releases bgfx. | Treat a busy owner as temporary contention. Retry after teardown and cancel the wait on detach. |
| M53 | Continuous camera changes could cancel every tile read. | Keep reads for addresses still visible and publish completed tiles incrementally. |
| M56 | Panning across 1024-pixel tiles could fill the native texture budget while only one tile remained visible. | Reserve visible hits and retain neighboring textures up to a 32 MiB target. Under pressure reuse the largest unreferenced slots first. |
| M56 | The debug APK contained the native library but three referenced classes were missing from DEX. Opening the first map crashed on Honor. | Verify definitions across all DEX files before the device run. A rebuild restored them. The original packaging failure has not been isolated. |
| M56 | The 6 MiB preview forced large displays down a level. Linear filtering then mixed neighboring child tiles inside a page. | Refine settled views in bounded submissions and clamp sampling per quadrant. Schedule the next Metal layout after the current pass. |
| M56 | Zoom tied camera presentation to tile delivery and oscillated at level boundaries. | Project cached tiles on each camera update, stabilize level selection and fade resident opaque tiles independently of overlays. |
| M56 | Reversing a deep pinch exposed the background around the shrinking detail grid. A world preview also lost detail after location centering. | Keep one bounded wider preview behind pending tiles and replace it after excessive magnification. |
| M56q | An offline base level of 7×8 tiles exceeded the 24-tile preview budget on Honor. Mir displayed only markers. | Downsample aligned groups at the base level, clip partial edges and retry only failed children. Keep the 6 MiB preview limit. |
| M56u | Animated neighbors exchanged viewport slots, and drawing the callout pointer invoked the dismissal callback named `close`. | Retain visible IDs, separate selection from the renderer batch and explicitly close the path. Exercise an open card through paused and moving frames. |
| M56u | Driving a pulse with normalized position changes caused large excursions at high zoom. | Keep scene positions fixed during appearance animations. Use a separate clock for the track cursor and place gallery gestures outside the map gesture handler. |
| M56u | Zoom could change a badge from four to two while its retained tap callback still listed four. | Publish group membership alongside the marker layer. Resolve both renderers’ taps by anchor ID against the latest published membership. |
| M56ab | A fixed grouping diameter left 13,387 visible objects unrepresented in the 100k scene on Honor. | Increase the diameter before enforcing the display limit. Count every omitted member and keep the navigator independent. |
| M56ah | An offline renderer replacement could deliver old taps to the new editor session. | Check renderer identity and content generation again at delivery. |
| M59 | The Honor portrait window stretched a 64 px grid to roughly 41 × 100 px on a landscape-native display. | Pre-rotate the vertices and swap the surface axes for quarter turns. Check the original sRGB PixelCopy capture to separate rendering from display color conversion. |
| M61 | A transient pre-submit timeout could retire a healthy scene. Separate rotations also accumulated against the same swapchain retry limit. | Retry before image acquisition completes, preserve pending uploads and reset the window retry count after a successful frame. Keep the device reconstruction limit process-wide. |
| M61h | A hidden offline picker disabled recovery on the tracking screen. | Use the active renderer identity and generation for recovery. Keep picker visibility independent. |
| M61l | Rebuilding the per-pin projection table during camera motion allocated entries that the next pose discarded. | Defer rebuilding until the camera settles. Keep admission and picking current on every frame. |
| M61m–o | A screen-aligned grid changed membership during pan and rotation. Cancelling an image transition could restore the old artwork on the next pose-only command. | Anchor grouping cells in world space. Keep the requested artwork separately from the frozen display mixture. |

- M61r–w. A tile arrival alone cannot prove stable recovery. Keep retries bounded across early failures. Give the secondary diagnostic pane a Canvas preview because two native owners can block each other.

- M61ag. Kotlin/Native omitted framework switches supplied through the cinterop task from the interop manifest. Keep renderer dependencies in the graphics definition so an external consumer receives the same link contract.

- M61al. A second touch during edge recovery could move the map before a hold was projected. Catch the displayed pose at touch down and settle only when the gesture ends or is retired.
- M61am. Switching from Lab to normal could leave merged Android resources behind. Remove only generated Lab resources and verify the resulting package before handing it off.
- PR #5. Android API 35 ranchu aborted inside Vulkan swapchain debug naming. Disable bgfx object names on Android and retain the crash buffer separately from normal test output.
- M78c. Per-tile color textures could exhaust all 64 slots and displace markers. Share RGB texels, reserve foreground draws first and shift path hit ranges when inserting vector geometry.
- M78b. Overlapping fills could exceed the overview work limit and leave a blank tile. Process opaque paint front to back and skip filled spans so each pixel is painted at most once.
- M78a. Mesh triangles could inflate a partially loaded grid’s apparent coverage and retire the zoom fallback early. Count the tile base once and ignore the triangular paint commands.
- M78c. Dense online tiles exceeded the triangle budget and low-resolution textures blurred street detail. Decode bounded contours, redraw local subdivisions and stage previews before full-resolution uploads. Keep the smaller grid selectable.
- M78s. On Honor, whole parent tiles exposed neighboring streets while panning near an offline boundary. Use the finest saved tile envelope for camera fit, elastic movement and clipping across active, fading and overview grids.
- 7.2.1. Missing SurfaceFlinger history could look like a slow frame. Require both presentations in one snapshot and exclude runs with gaps or resets from comparisons.
- 7.2.4. Nested rings with matching direction became holes under even-odd filling. Use nonzero winding for indexed vector tile fills to match the CPU contours and preserve even-odd defaults elsewhere.
- 7.2.12. Dense geometry exceeded packing limits. Share road joins and triangulate bounded winding strips. The [host probe](../../benchmarks/mir/README.md#indexed-tile-preparation) still falls back on four of five whole tiles. Keep the CPU reference available for the mobile comparison.
- 7.2.12. A large minimum-level grid could exhaust the overview budget before any tile read. Separate page grouping from downsampling and include both in the cache key. Keep the existing frame limits.
- BM-13. Preserve the fitted camera and vector stroke sampling. Filter in native code and prioritize smaller central pages without adding persistent preview data.
- 7.2.12. Retain the CPU default with owner approval. Indexed regressed on Honor High and still needs raster fallback. Keep it opt-in for further experiments.
- 7.3.8.2. The owner selected adaptive startup for dense vectors after the [phone comparison](../../benchmarks/mir/README.md#phone-adaptive-startup). Apply the same admission policy across tile types after the [raster check](../../benchmarks/mir/README.md#honor-raster-startup). Keep the 2/4 vector baseline for A/B and leave eight-way preparation in Lab.
- M78d.8. Chart reduction removes measurements needed for track colors. Align the selected display times during raw telemetry reading and keep independent edge values at run boundaries.
- M78i. Intersect the actual staged triangles in eye depth. Both gesture endpoints use the elevation under the previous centroid, even at a ridge.
- M78k. Use one opaque ribbon in Lab. A second coplanar stroke can fight the depth of sloping joins.
