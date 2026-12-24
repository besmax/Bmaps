# Mir public distribution audit

See the [M80.4 post-release audit](#m804-post-release-audit) for the current recommendation and risk owners. The original findings below describe the pre-release checkout.

M79.1 · 2026-12-22 · [besmax/Bmaps at 76fd48b9](https://github.com/besmax/Bmaps/tree/76fd48b96eb174add9bbda28141d5f57e0604a7a/mir)

**Hold public release. Keep the composite.** A separate project can already resolve one Compose dependency, run a floor plan on the JVM and link both mobile targets from local files. A developer trying to display a GPU scene still has to build a presenter. A JVM developer can compile a tile viewer that fails on its first visible tile. Changing the repository location would solve neither problem.

Target an explicitly scoped **0.x preview**. Offer one documented dependency for Compose and one for Kotlin without UI. Ship one coherent set of variants. Keep the Android native AAR transitive. Keep bgfx, the current CPU vector default and source-only Direct experiments. Leave the source repository decision open. [Stage 10](NATIVE_MAP_RENDERER.md#stage-10-prepare-independent-maven-distribution-m79m80) owns sequencing. [Implementation status](../5_IMPLEMENTATION_PLAN.md#mir-distribution) distinguishes historical acceptance from the experiments below.

## Release decisions

P0 blocks an external release of the proposed product. P1 must be fixed, isolated behind an explicit experimental contract or excluded from the supported surface with a tested alternative. P2 can wait while its limitation remains visible. The priorities assume a mobile GPU renderer with a useful standalone plane.

| Priority | Risk to a consumer | Decision before release |
| --- | --- | --- |
| P0 | A public JVM call can fail with a linkage error | [Define target capabilities](#what-a-new-consumer-gets) and make unsupported calls safe or unavailable. |
| P0 | A first mobile frame requires copying host infrastructure | [Deliver one complete presentation path](#from-a-scene-to-a-displayed-frame) on Android and iOS, including loss and replacement. |
| P0 | A binary recipient cannot reliably recover the required notices or determine permitted use | [Clear redistribution](#rights-and-repository-choice) and test the material reaching a downstream app. |
| P0 | No verified public namespace, immutable release bundle or authorized publisher | [Choose the channel](#rights-and-repository-choice) and verify the [entire release](#artifact-and-compatibility-risks) before upload. |
| P1 | Valid stream settings can yield frames the provided cache cannot upload. Rebuilding equivalent sources can reject an update | [Bind admission to presenter capabilities](#streaming-and-lifetime) and make source lifetime explicit. |
| P1 | Kotlin and native versions can diverge. Public declarations expose implementation details | [Narrow and check the API](#artifact-and-compatibility-risks) before promising compatibility. |
| P1 | The shipping integration and standalone renderer exercise different paths | [Test both owners](#ownership-after-stage-91) and [run mobile consumers](#verification-and-onboarding) from the exact artifacts. |
| P2 | Large scenes pay for offscreen objects. Cartography shares the binary. Exported documentation assumes the parent checkout | Measure [cost and precision](#a-plane-outside-cartography) and separate contributor material. |

## What a new consumer gets

The [connection example](../../mir/README.md#connecting-mir) assumes a configured Compose Multiplatform project. The snapshot lives in an explicitly selected local repository. There is no public version to paste into a new app. The [quick start](../../mir/GUIDE.md#quick-start) tests a pick in memory. The [cookbook](../../mir/COOKBOOK.md#image-inspection) is particularly useful once the reader knows which path they need.

| Starting point | What actually happens at this revision |
| --- | --- |
| Kotlin plane | [MirScene](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MirScene.kt) snapshots ordered objects and builds a pickable frame. A JVM project with only `mir-core` resolved core, coroutines, Kotlin stdlib and annotations. No UI, provider, network, DI or storage dependency was needed. |
| Declarative scene | [MirMap](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirMap.kt) presents a scene through Compose Canvas. Even `MarkerMode.Native` here selects batched artwork. [MirSurfaceMap](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirSurfaceMap.kt) places overlays on a surface supplied by the caller. |
| Streaming plane or geographic map | [MirView and the geographic MirMap overload](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/MirView.kt) drive a frame clock and a synchronous presenter callback. The caller supplies the window, generation and presenter. The geographic overload also computes a Mercator viewport. |
| Mobile session | [MirSession](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/MirSession.kt) attaches a token, changes camera and source registrations and drains reads. [Native attachment](../../mir/native/src/core/mir.cpp) stores a resource with an empty initializer. The Android and iOS driver read helpers are internal. Registering a byte source does not feed the tile stream or start bgfx. |

**JVM reproduction.** In an independent KMP JVM project with the mobile publication and an empty native library directory, the pin and camera worked. Opening a managed renderer and registering one 2 × 2 RGBA tile succeeded. The first `update` reached [tilePlan](../../mir/mir-core/src/jniMain/kotlin/bes/max/mir/tiles/TilePlatform.kt), then [MirJni](../../mir/mir-core/src/jniMain/kotlin/bes/max/mir/MirJni.kt) threw `UnsatisfiedLinkError: no mir in java.library.path`. Supplying the separately built host library made the same draw, recovery and cluster probe pass. The [JVM smoke](../../mir/verification/publication-consumer/src/jvmMain/kotlin/smoke/JvmSmoke.kt) exercises pure Kotlin and fixtures. It misses this path.

Start with a supported pure JVM scene subset. Keep JNI host testing. Inventory streaming, vector decoding, path rasterization, capacity and clustering by actual linkage. Move optional calls behind a capability boundary that fails before resource allocation, with a typed reason wherever possible. Test a clean JVM without native search paths and a matching native control. Shipping desktop natives for every OS and architecture is a separate product decision.

## From a scene to a displayed frame

The public APIs describe useful pieces but leave a large gap between the cookbook and an installed app. [Android](../../mir/mir-core/src/mirAndroid/kotlin/bes/max/mir/graphics/MirBgfxAndroidNative.kt) exposes integer statuses, raw handles, file paths and packed arrays. [iOS](../../mir/mir-core/src/mirIos/kotlin/bes/max/mir/MirIosBgfxRaster.kt) wraps a main-thread Metal layer. The [Bmaps Android host](../../core/map-engine/src/mirAndroid/kotlin/bes/max/bmaps/core/mapengine/render/MirGraphicsSurface.android.kt) handles resize, retries, upload, submission and teardown. A consumer should not have to reconstruct its state machine.

Provide a small plane-first Compose host with sensible measured defaults. Accept one viewport, ordered content and interaction callbacks. Keep the managed Kotlin owner usable without Compose. Allow a custom presenter as an advanced path. Use the same lower-level instance throughout. Keep camera authority, cache and demand queue unique per view. A map convenience layer can add projection and addressing. Retain the useful existing overloads through an explicit migration policy.

The [coordinator](../../mir/native/include/mir/graphics/bgfx/bgfx_coordinator.h) permits several windows under one process lease. [Raster uploads](../../mir/native/include/mir/graphics/bgfx/bgfx_raster.h) target the sole primary window. Two independent mobile raster hosts cannot assume simultaneous ownership. Handle contention, retry after release, keep failed stops owned and reject late callbacks by surface generation. Exercise A → B → A navigation with overlapping lifetimes and a same-size replacement. Publish the concurrency limit. Keep the [confirmation distinction](../../mir/GRAPHICS.md#frame-identity-and-confirmation) between a submitted frame and a physically displayed one.

## Streaming and lifetime

These observations use the [stream implementation](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/OwnerStream.kt), [managed API](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/MirRenderer.kt) and an external JVM consumer with host JNI.

| Probe | Observed result | Consequence and first regression |
| --- | --- | --- |
| One 2048² transparent raw tile on a matching viewport. Set visible, encoded, decoded and scratch limits to 32 MiB each | With 16 MiB upload allowance the settled frame reported `limited=false`, zero failures and one 16 MiB image. A fresh [TextureSlotCache](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/TextureSlotCache.kt) rejected the staged frame before any upload. At 8 MiB the planner produced a 4 MiB image and one upload succeeded. | [Admission](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TilePages.kt) respects caller limits. The cache has a fixed 8 MiB ceiling. Negotiate the effective limit for this presenter and test cold, warm and over-budget frames. Preserve custom presenters with higher limits. |
| Submit the same vector source twice, then reconstruct it with identical grid, reader, layer list, style and paint revision | Two successes followed by `InvalidArgument`. [The factory](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/MirTileSource.kt) creates a fresh painter. A changed reader also resets cached work. | `MirView` evaluates the declaration in `snapshotFlow` and converts rejected updates to exceptions. Provide retained factories or an explicit declaration identity. Check camera-only recompositions, a real reader replacement and a style change. Never keep a retired reader alive for a cache hit. |
| Return `ContextLost`, then update the same generation | Viewport remained set and update returned `AlreadyAttached`. Suspension and a newer generation succeeded. | The [documented recovery sequence](../../mir/README.md#streaming-tiles) works. Make the lost state visible and ensure the default host performs that sequence before accepting fresh input. |
| Await a frame outside a detached renderer’s owner job. Cancel and join that job with the dispatcher still alive | The waiter was still active after 200 ms. Explicit close ended the receive with `ClosedReceiveChannelException`. | Cancellation alone leaves the tick channel open. Tie the presenter to the owner, define a terminal signal and test concurrent disposal, close during a borrow, drop, reattach and cancellation during read or paint. |

Preserve confinement and non-cancellable draining. [Opening a stream](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileStream.kt) rejects several dispatchers but cannot prove thread affinity. Serial work on a pool may move between threads. Provide a safe owner by default. Keep the synchronous borrow inside `draw` and release it even on exceptions. [TileWork](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/tiles/TileWork.kt) validates sizes and rechecks cancellation after work. A synchronous native decode may still delay retirement. Measure worst-case drain and idle ticks. The vector painter reserves 128 MiB scratch per worker for full 512² inputs. That estimate needs measured peak memory and visible diagnostics for insufficient capacity.

## Ownership after Stage 9.1

The [earlier audit](MIR_BOUNDARY_AUDIT.md#stage-91-recheck) records the package split and the parts already transferred. Its original export failures did not recur here. The boundary tests passed. A directed dependency check cannot establish which side owns a reusable algorithm. Use the [module rule](../3_MODULES.md#4-core-layer-infrastructure-shared-ui--data) on each operation.

| Current evidence | Recommended boundary and comparison |
| --- | --- |
| [MirTileFrames](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/tiles/MirTileFrames.kt) plans demand, refinement and metadata recovery. [MirZoomBlend](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirRenderer.kt) owns retained coverage. Mir’s painter returns a texture. | Keep one live scheduler in Bmaps. A second owner needs feature references, labels and picking tied to the accepted draw, including parent replacement. Run [TS6](MIR_TILE_STREAMING.md#delivery-and-exit-tests) sequentially on identical traces before transferring each behavior. A settled two-column raster comparison cannot establish vector or motion parity. TS6 is a migration gate, independent of Maven delivery. |
| [FrameSubmission](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/graphics/FrameSubmission.kt) tracks accepted identity. [AndroidMirRenderer](../../core/map-engine/src/mirAndroid/kotlin/bes/max/bmaps/core/mapengine/render/AndroidMirRenderer.kt) translates status numbers, handles contention and retries teardown. | Extract reusable surface ownership, typed outcomes, cache invalidation and accepted-frame identity into Mir. Let Bmaps attach its inspection record, choose fallback UI and own app lifetime. Compare stale detaches, partial submissions, accepted picks and recovery in both clients. |
| [MapMarkerLayer](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/overlay/MapMarkerLayer.kt) indexes, filters and ranks entries. [MirInteraction](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/render/MirInteraction.kt) hits markers and paths. [VectorInspection](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorInspection.kt) reconstructs visible fragments for queries. | Share indexing, clipping and submitted-hit geometry after measuring query latency and allocation. Keep application priority, location, accessibility, callouts and Compose ownership in Bmaps. Preserve selection at overlapping IDs, tilted edges and native-to-Compose handoff. A spatial cluster index has different semantics from a ranked visible set. |
| [PackageTransferStorage](../../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/transfer/PackageTransferStorage.kt) calls [OfflineVectorStyle](../../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/OfflineVectorStyle.kt). `inspect` uses current paints and a mesh budget. [LocalPackageRepository](../../domain/map-builder/src/commonMain/kotlin/bes/max/bmaps/domain/mapbuilder/repository/LocalPackageRepository.kt) uses the dense predicate. | Separate Bmaps v1 compatibility and data limits from visual style evolution. Freeze valid, empty, unsupported and malformed packages before palette or decoder changes. Keep MBTiles, transport, credentials, provider policy and package lifetime in Bmaps. This coupling does not require adding a package API to Mir. |

## A plane outside cartography

[Plane math](../../mir/native/src/camera/plane.cpp) and [tile clipping](../../mir/native/src/tiles/plan.cpp) have no geographic input requirement. The [floor plan](../../mir/verification/publication-consumer/src/commonMain/kotlin/smoke/FloorPlan.kt) actually exercises room extrusion, a tilted round trip and label history on JVM. The independent pin and raw tile probes add picking and demand. They establish utility beyond maps. They leave visual and gesture acceptance open.

* **Precision.** [SceneViewport](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/SceneViewport.kt) uses absolute doubles. In a 400 × 200 JVM viewport at 10,000 px/unit and zero rotation, unprojecting then projecting (200.5, 100) returned x = 200.5 with center x = 0 and x = 200 with center x = 10¹². The half-pixel delta rounds away before projection. Document local origins, test rebasing across seams and distinguish unrestricted extent from uniform precision. The native split representation cannot recover an already rounded input.
* **Visible work.** With one on-screen pin and all remaining pins far outside the viewport, `MirScene.frame` emitted 1, 1,000 and 10,000 items respectively. [SceneFrame.pick](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/SceneFrame.kt) scans backwards. Projection, detail maps and sorted cluster membership cost work even when almost nothing is visible. The caller currently bounds the list. Benchmark a retained visible index before adding one. Preserve order and LOD history. Test the same trace with clipping, transparency and a selected pin.
* **Pixel formats.** `SceneImage` copies straight-alpha RGBA. [TextureImage](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/GraphicsFrame.kt) borrows premultiplied bytes and caches opacity. Put the conversion and lifetime in a named adapter. Exercise translucent edges and a changed source buffer. The built-in raster painter takes raw pixels. Encoded PNG/JPEG require a custom painter.
* **Packaging.** [CMake](../../mir/CMakeLists.txt) puts camera, cartography, vectors and raster into one native target. Mobile core brings graphics even for geometry-only clients. The Kotlin plane can work without Compose. [Label layout](../../mir/mir-compose/src/commonMain/kotlin/bes/max/mir/compose/vector/VectorLabelLayout.kt) lives in Compose. Keep a small number of public coordinates. Isolate pure algorithms internally first. Split artifacts only for a demonstrated dependency, size or upgrade benefit. Avoid two copies of the bgfx runtime.
* **Schema assumptions.** The [vector bridge](../../mir/native/src/vector/vector_api.cpp) and [offline scene](../../mir/native/src/vector/offline_scene.cpp) use `name` for some labels. [StandardPoi](../../mir/mir-core/src/commonMain/kotlin/bes/max/mir/graphics/StandardPoi.kt) embeds icon categories and zoom thresholds. Keep those as optional cartographic defaults. Test a scanned drawing with non-XYZ origins and an MVT schema using room codes instead of `name`. Let the caller supply field selection, language and priorities.

## Artifact and compatibility risks

The [local publisher](../../mir/build-logic/src/main/kotlin/mir.local-publishing.gradle.kts) correctly refuses ordinary remote destinations, Maven Local, samples, Direct and incompatible profiles. Preserve that boundary. The fresh mobile repository contained 12 modules, all `bes.max.mir:…:0.1.0-SNAPSHOT`. Each of core and Compose contributed a root plus JVM, Android and two Apple variants. The other two were the native Android AAR and JVM test support.

| Inspection | Implication |
| --- | --- |
| All 12 POMs declared a URL and license. None had project name, description, developers or SCM. Ten source JARs, no Javadoc JARs and no detached signatures. Four checksum formats were present. | Complete and verify every publication. The missing sources are for native Android and test support. Keep test support, portable variants and samples local unless separately supported. Include corresponding native sources, pinned inputs and usable API documentation. |
| With [Gradle Module Metadata](https://docs.gradle.org/current/userguide/publishing_gradle_module_metadata.html) enabled the clean project selected `mir-core-jvm`. Forcing POM-only resolution of the root produced unresolved Mir imports. The Apple API variant also references a classified cinterop KLIB. | Promise Gradle KMP consumption from a Maven repository. Preserve every `.module`, variant redirect, dependency, classifier and checksum. A directory listing or POM-only mirror is insufficient. Verify exact release versions across the graph after transport. |
| JVM class major version 65 in core, Compose and test support. Android library classes were 55. The JVM core and Compose API variants inspected lack `org.gradle.jvm.version`. | JDK 21 bytecode on desktop and JVM 11 bytecode on Android are separate decisions. Set and test an explicit minimum against older and current consumers. Distinguish toolchain requirements from runtime requirements. The [catalog](../../mir/gradle/libs.versions.toml) pins the producer. |
| The [JVM core dump](../../mir/mir-core/api/jvm/mir-core.api) has 198 lines starting with `public ` and 1,462 public function entries including generated members. [Android ABI inspection](../../mir/verification/android_abi.py) selects two classes. | Classify stable, experimental and internal declarations. Use opt-in annotations, deliberate signatures and deprecations. Prioritize camera, ordered layers, picking and ownership. Keep raw backends, packed packets, comparison modes and tuning outside the stable promise. Review constructor defaults, data-class copies, sealed type evolution, overload resolution and behavior beyond [binary checks](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html). |
| Android runtime metadata requests the native version with `requires`. [JNI creation](../../mir/native/src/platform/android/android_jni.cpp) passes the C version compiled into the same library. | A forced or transitive version conflict can pair Kotlin with another native binary. No mismatch crash was reproduced. Align versions automatically and reject incompatible pairs early. Compare JNI descriptors, C sizes, offsets, exports and packed protocol revisions separately. Retain the C ABI probe. Treat C++ headers as source contracts pending an explicit distribution decision. |
| Release `libmir.so` sizes in bytes were 3,234,352 (arm64-v8a), 2,498,840 (armeabi-v7a), 3,352,776 (x86), 3,376,712 (x86_64). The ARM64 dynamic table exposed 5,883 definitions, including 5,524 `_Z` names, 36 JNI and 54 `mir_` entries. | These are uncompressed libraries. Audit [symbol visibility](https://developer.android.com/ndk/guides/symbol-visibility) with an allowlist preserving the declared C and JNI boundary. Test another native library and another bgfx dependency. Keep debug symbols by build ID. A collision remains a risk. |
| The [cinterop definition](../../mir/mir-core/src/nativeInterop/cinterop/mir-renderer.def) propagates eight framework flags and the archive tasks embed five static libraries. | Inspect release load commands, symbol ownership and deployment targets after the final app link. The [Apple experiment](#independent-reviews) supports reducing unnecessary dependencies. Keep framework ownership with the consuming app. |

## Rights and repository choice

The [current license and provenance policy](../18_LICENSING_AND_PROVENANCE.md#public-and-commercial-permissions) covers Mir. [PolyForm Noncommercial 1.0.0](https://polyformproject.org/licenses/noncommercial/1.0.0) restricts use and specifies notice delivery. Public source access alone gives no general commercial permission. Preserve the license and [required lines](../../NOTICE) verbatim. License changes, including a separate Mir license, require a rights review and explicit owner decision.

The POM properties omit the literal notice prefixes. Original source headers retain them. The Mir-only export lacks the root license, notice and commercial policy documents referenced by those headers. The inspected binaries lack a dedicated project license and notice resource. The [artifact verifier](../../mir/verification/publication_check.py) checks bgfx notices byte-for-byte in the native AAR and cinterop KLIBs. An app linking a static archive needs a reliable path to those notices too. Supply synchronized texts, machine-readable license metadata and downstream packaging instructions. Verify the final Android assets and iOS app resources. Inventory linked objects, static runtimes, shaders, modifications, fixtures and contributor rights against the [pinned inventory](../../mir/deps/bgfx.lock.json). The device `libbimg.a` contained ASTC and image objects. An upstream source directory alone cannot establish what shipped.

| Channel | Assessment |
| --- | --- |
| Maven Central | Preferred for anonymous use with standard Gradle configuration, conditional on owner approval, eligibility and namespace. [Publisher terms](https://central.sonatype.org/publish/producer-terms/) distinguish unrestricted open-source projects and commercial use, address tiers, rights grants and permanence. Confirm treatment of this license and any cost before committing. Neither free eligibility nor automatic rejection is established. |
| Owner-controlled public HTTPS Maven repository | Fallback if Central is unsuitable. Require one documented group-filtered repository, anonymous reads, immutable release paths, complete metadata, atomic activation, backups and ongoing hosting. Test a cold anonymous client. Avoid competing sources for one version. |
| GitHub Packages | [Gradle authentication](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry) introduces credential setup for installation. Poor fit for the first-run goal. A source build service would also have to reproduce all native tools and Apple outputs. |

The local group proves no namespace control. Consider `io.github.besmax.mir` under a verified `io.github.besmax` or a verified reverse domain. [Namespace rules](https://central.sonatype.org/register/namespace/) allow the Kotlin package to stay unchanged. No account or ownership check was performed. Coordinate migration touches both catalogs, substitution, repository filters, publication checks and tests with literal strings. Seek approval before editing those tests.

Use the [KMP publication model](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-lib-setup.html) on one macOS producer. For Central, follow [artifact requirements](https://central.sonatype.org/publish/requirements/) for non-POM sources and documentation, complete POMs, MD5/SHA-1 sidecars and detached PGP signatures. Retain SHA-256/SHA-512 for verification. A Git tag signature alone cannot sign Maven files. Bind source revision, tool versions, native inputs, artifact hashes and license inventory to the candidate. Keep ordinary PRs secret-free. For authorized delivery use [user-managed deployment](https://central.sonatype.org/publish/publish-portal-api/) with a distinct validation and promotion decision. Even validation uploads leave the machine. Recover a published defect by pinning a prior good release or issuing a new version.
## Verification and onboarding

The [distribution job](../../scripts/ci/mir_distribution.sh) isolates producer and consumers, removes the producer before resolution and verifies Bmaps from another export. Preserve it. It borrows the repository launcher, feeds the library catalog to the small consumer and exercises a single toolchain. The [full CI workflow](../../.github/workflows/ci.yml) runs Bmaps mobile tests separately. Its native job covers DEM. A passing PR leaves these release questions open.

* **Which code ran?** Add explicit standalone Mir CTest, host JNI, Kotlin, Compose and Apple test runs with test counts. Keep sanitizer and malformed-input cases for buffers, geometry, vector decoding and shutdown. Test failed attachment, back pressure and explicit close with pending work. A successful archive check or linked executable cannot exercise Kotlin-to-native dispatch.
* **Which backend ran?** The distribution script selects `-Pmir.driver=bgfx`. [The Android adapter](../../core/map-engine/src/mirAndroid/kotlin/bes/max/bmaps/core/mapengine/render/AndroidMirRenderer.kt) requests Vulkan for a non-null override. Also run the default automatic path, including bgfx GLES recovery, and iOS Metal. Verify Direct and sample probes are absent from shipping binaries. The public Kotlin implementation selector can still mention Direct.
* **Which pixels were accepted?** Compare a local drawing with holes and translucent overlays, a sparse pyramid, MVT labels, dense pins, selection and rotation through loss and recreation. Track first useful frame, frame-time tails, idle work, allocations, resident CPU/GPU bytes, upload stalls, drain and visual deltas on matched traces. Use the existing [budgets](../../mir/README.md#m05-frozen-budgets) where applicable. Keep simulator evidence separate from physical timing. Recheck Android package alignment and [runtime page compatibility](https://developer.android.com/guide/practices/page-sizes) separately.
* **Can a new project start?** Give a new reader a non-map example first, then an optional map. Show one version, one dependency, a visible result and a hit, with no Bmaps catalog, native build, credentials or test module. Include source revision, target matrix, permission to use, failure recovery, owner thread, units, alpha, residency and the single-raster-host limit. Explain Canvas, automatic GPU presentation and manual presentation by intended use. Keep the recipe executable against the exact release.
* **Can another maintainer reproduce it?** The export owns settings and build logic but has no launcher. Parts of [README](../../mir/README.md) rely on the parent documentation and benchmarks. Supply a pinned build entry point or verified external prerequisites, portable documentation links, original notices, input retrieval and archive checks. Link versioned Dokka and worked examples from the installation page. Test the exported docs as well as root links. Documentation coverage measures presence.

## Independent reviews

Claude Opus High (`claude-opus-5-5`) completed first. Gemini Neon High (`gemini-4-neon-high`) then reviewed the same source material in a separate directory. Both received the same open-ended brief, abridged tree and selected committed Kotlin, native, Gradle, CI, consumer and documentation extracts. Neither received the other findings or this audit. The original 304,109-byte packet had SHA-256 `011887ed6e6b8ce3606659a6dc21840809043a9ac98a9bf8c33234f13b81e5c6`. Neon reported input truncation in `OwnerStream`. A separate 158,112-byte Neon pass covered the omitted material with additional mobile and lifecycle code and returned the requested end marker. These are source reviews of excerpts. The artifact experiments and final judgments below are separate.

Both recommended holding release. Opus emphasized release identity, source retention, thread confinement and native version pairing. Neon gave greater weight to the missing host, mobile packaging and the split between the public stream and Bmaps. The decisions above accept the common concerns with the following qualifications.

| Question raised | Check and disposition |
| --- | --- |
| Can a Canvas preview ship before the GPU host? | Opus allowed a smaller preview. Neon required GPU presentation. Require a working mobile host for the proposed renderer. An independently scoped geometry library would need a different release decision. A wholesale Bmaps stream cutover would add unrelated migration risk. |
| Is the present group invalid? Which repository comes first? | Evidence establishes no ownership. Opus preferred static hosting first. Neon favored Central with verified coordinates. Prefer the standard repository if eligible, with a hosting fallback determined before freezing coordinates. |
| Does JVM session creation crash? | The production session factories are [Android](../../mir/mir-core/src/androidMain/kotlin/bes/max/mir/AndroidMirDriver.kt) and [iOS](../../mir/mir-core/src/iosMain/kotlin/bes/max/mir/IosMirDriver.kt) declarations. The reproduced public JVM failure is visible tile planning. |
| Will R8 inevitably remove JNI names? | An unsigned minified app with the standard optimized AGP rules retained `MirJni` and the referenced `clusterCreate`, `clusterDestroy` and `create` names in DEX. The merged rules covered native methods. Reject the unconditional crash claim. Check all bindings at runtime and supply targeted [consumer rules](https://developer.android.com/topic/performance/app-optimization/keep-rule-examples) where necessary. |
| Does Apple reject the binary? | The original flags added IOKit and OpenGLES load commands. Linking a device C consumer without both flags succeeded, including forced archive loading. Inspect the final KMP app and remove unnecessary flags if confirmed. [Guideline 2.5.1](https://developer.apple.com/app-store/review/guidelines/#software-requirements) requires public APIs. Load commands alone cannot predict a review result. |
| Can an empty iOS frame lose styling? | **P1.** A 400 × 200 empty `GraphicsFrame` with pitch 30 and background `0xffcc1133` produced `[-4, 2, 30, 400, 200, -3403469]` in published Kotlin. [The iOS bridge](../../mir/mir-core/src/mirIos/kotlin/bes/max/mir/MirIosBgfxRaster.kt) omits this array when count is zero. It takes the plain atlas route. Test the clear and recovery from zero to one draw on both platforms. No pixel capture was made here. |
| Does a bad call imply a native failure under supported use? | Owner-thread destruction is a precondition. Short upload buffers and stale owners have rejection paths. A valid-use crash was not established. Keep negative tests at the public boundary. The session event flow is intentionally bounded and lossy. Use observable state for facts a late subscriber must recover. |
| Do pinned shaders or probes prevent a standalone build? | The clean mobile build used verified prebuilt shaders. Sample-specific paths are disabled for publishing in the [Android convention](../../mir/build-logic/src/main/kotlin/mir.android-native.gradle.kts) and [Apple archive task](../../mir/build-logic/src/main/kotlin/MirIosArchive.kt). Keep separate checks for regeneration and shipped symbols. |

## Local evidence

The branch started at the same commit returned by `git ls-remote origin refs/heads/main`. These checks used macOS ARM64, JDK 21, Gradle 9.3.1, Kotlin 2.4.10, AGP 9.1.0, Android SDK 37 and local tool caches. The Mir repository was fresh. The Gradle user home was warm. No network publication, account, signing or license operation was attempted.

### Isolated producer and consumer

Run from the Bmaps root with the pinned archives already available. The commands below consolidate the successful invocations and use a fresh temporary path. A system `gradle` was missing for the first configuration run and the sandbox blocked the wrapper cache. The repository launcher with normal cache access resolved both issues.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmake/3.22.1/bin:$PATH"
export GRADLE="$PWD/gradlew"
a=$(mktemp -d)
git archive 76fd48b9 mir | tar -xf - -C "$a"
mkdir -p "$a/mir/build/deps"
cp mir/build/deps/*.tar.gz "$a/mir/build/deps/"
unset MIR_DEPS_DIR
python3 -B "$a/mir/verification/prepare_bgfx.py"
(cd "$a/mir/verification" && python3 -B -m unittest test_shared_bgfx_link test_shared_bgfx_m21_link compare_vulkan_test test_android_abi publication_test)
run_gradle() {
    "$GRADLE" --offline --no-build-cache --no-configuration-cache --console=plain --max-workers=2 \
        -Pkotlin.compiler.execution.strategy=in-process -Pandroid.builder.sdkDownload=false "$@"
}
run_gradle -p "$a/mir" -Pmir.checkAbi=true -Pmir.publicationRepository="$a/repo" \
    checkKotlinAbi publishAllPublicationsToMirLocalRepository
python3 -B "$a/mir/verification/publication_check.py" "$a/repo" mobile
python3 -B "$a/mir/verification/android_abi.py" "$a/repo"
python3 -B "$a/mir/verification/check_mobile_linkage.py" android "$ANDROID_HOME/ndk/28.2.13676358" \
    "$a"/repo/bes/max/mir/mir-android-native/*/*.aar
cmake -S "$a/mir" -B "$a/jni" -G Ninja -DMIR_HOST_JNI=ON -DCMAKE_BUILD_TYPE=Release
cmake --build "$a/jni" --target mir_core -j 2
cp -R "$a/mir/verification/publication-consumer" "$a/consumer"
mkdir -p "$a/consumer/gradle"
cp "$a/mir/gradle/libs.versions.toml" "$a/consumer/gradle/"
# Move the disposable producer away to reproduce the original run after its removal.
mv "$a/mir" "$a/unused-producer"
test ! -e "$a/mir"
run_gradle -p "$a/consumer" -Pmir.publicationRepository="$a/repo" verifyJvmPublication \
    :android:verifyAndroidPublication linkDebugExecutableIosArm64 linkDebugExecutableIosSimulatorArm64
python3 -B mir/verification/check_mobile_linkage.py ios \
    "$a"/consumer/build/bin/iosArm64/debugExecutable/*.kexe \
    "$a"/consumer/build/bin/iosSimulatorArm64/debugExecutable/*.kexe
"$ANDROID_HOME"/build-tools/36.1.0/zipalign -c -P 16 4 "$(find "$a/consumer/android/build" -name '*.apk' -print -quit)"
```

All 25 configuration tests passed. The producer completed 205 tasks including ABI verification and file publication. [Repository validation](../../mir/verification/publication_check.py), Android signatures and mobile linkage passed. The consumer completed 48 tasks, ran the JVM floor plan, packaged a debug APK and linked both Apple executables. The four Android ABIs linked an API 29 C client and passed 16 KB ELF checks. The APK passed the ZIP check. Both Apple executables were ARM64 with minimum OS 16.0 and the expected C symbols. Warnings included atomic alignment in bx on x86, redundant Kotlin conversions and Apple linker diagnostics about Kotlin/Native cache archive members. Investigate these with the release toolchain.

### Temporary probes

These were disposable external projects and individual measurements. The commands identify the runs, with inputs described here for regression test design. They are separate from the checked-in consumer.

* **JVM.** The offline cache lacked the plain Kotlin JVM plugin marker. The successful project used a KMP JVM target, `jvmToolchain(21)`, one `commonMain` dependency on the core snapshot and exclusive resolution of the Mir group from the fresh repository. A JavaExec task set `java.library.path` to the chosen directory. `run_gradle -p "$a/plane" -PnativeDir=empty run` failed at the first visible tile. `run_gradle -p "$a/plane" -PnativeDir=jni run` completed with the separately built host library. With `metadataSources { mavenPom(); ignoreGradleMetadataRedirection() }`, `run_gradle --no-daemon -p "$a/plane" -PpomOnly=true --rerun-tasks compileKotlinJvm` failed as described above.
* **Scene cost.** The host JNI run with cancellation checks used a 400 × 200 viewport, scale 2, one 24 px pin at (4, 2), the rest at x ≥ 10,000, one shared image and a fixed layer. After 15 warmups, 41 samples of frame construction gave median/p95 of 3.9/6.3, 348/406 and 855/1,022 μs at 1, 1,000 and 10,000 pins. Item count and the pick at (208, 104) were checked outside the timer. A separate run reached 2,322 μs p95 at 10,000. Use the item counts as structural evidence. These short runs establish no mobile frame budget.
* **Android.** `run_gradle --no-daemon -p "$a/shrink" assembleRelease` passed after fixing the temporary plugin mapping and namespace. A Java application called cluster creation, close and session creation from `onCreate`. It used `proguard-android-optimize.txt` with no app-specific rules. Inspected R8 configuration, mapping, DEX with `dexdump` and native exports with `llvm-nm -D --defined-only`. `"$ANDROID_HOME"/build-tools/36.1.0/zipalign -c -P 16 4 "$a"/shrink/build/outputs/apk/release/*.apk` passed.
* **Apple.** Extracted the five archives from the device cinterop KLIB. Inspected `ar -t libbimg.a`. A C program calling `mir_bgfx_stop(0)` linked with `xcrun --sdk iphoneos clang -target arm64-apple-ios16.0 -o reduced check.c *.a -lc++ -lz -framework Metal -framework UIKit -framework CoreGraphics -framework QuartzCore -framework CoreFoundation -framework Foundation`. Repeated with `-framework IOKit -framework OpenGLES` and separately with `-Wl,-all_load`. Compared `xcrun otool -L` output. This only tests linkage.

Minimal failing JVM path from the probe with the core snapshot and an empty native library path.

```kotlin
import bes.max.mir.*
import bes.max.mir.tiles.*
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val view = SceneViewport(Camera(0.0, 0.0, 2.0, 0.0), 400, 200)
    val limits = TileLimits(1, 1, 2, 1000, 16, 8, 4096, 4096, 4096, 4096, 4096)
    val renderer = (openMirRenderer(this, limits) as MirResult.Ok).value
    try {
        val grid = TileGrid("scan", 1, listOf(TileLevel(1, 2, 2, 2, 2, 1.0)),
            listOf(SceneBounds(0.0, 0.0, 2.0, 2.0)))
        val source = MirTileSource.raster(grid, TileReader { _, _ -> MirResult.Ok(ByteArray(16) { -1 }) })
        check(renderer.layers { tileLayer("scan", source) } is MirResult.Ok)
        check(renderer.update(view, 1) is MirResult.Ok)
    } finally {
        check(renderer.close() is MirResult.Ok)
    }
}
```

Copied the code block into a separate project with the same Gradle configuration. `run_gradle --no-daemon -p "$a/minimal" -PnativeDir=empty run` reproduced the linkage error. `run_gradle --no-daemon -p "$a/minimal" -PnativeDir=jni run` passed.

### Focused repository checks

```sh
python3 -B -m unittest scripts.test_mir_distribution scripts.test_mir_shared_link scripts.test_map_engine_layout scripts.test_map_engine_packages scripts.test_mir_surface_session scripts.test_mir_boundary
JAVA_HOME=/opt/homebrew/opt/openjdk@21 python3 -B scripts/check_mir_kdoc.py
python3 -B -m unittest discover -s scripts -p 'test_check_docs.py'
python3 -B scripts/check_docs.py
python3 -B scripts/license_headers.py
git diff --check
```

The 23 focused boundary and distribution tests and 17 documentation checker tests passed. The KDoc scan covered 901 declarations in 104 files. The documentation, notice and whitespace checks passed. This audit did not rebuild Bmaps, run the complete workflow, launch a mobile app or measure mobile performance. Physical Apple hardware was unavailable.

## M80.4 post-release audit

**Recommend accepting Stage 10 for the alpha01 preview.** Scope is the published Kotlin libraries and their integration at `b3cddde2`. The [release evidence](../5_IMPLEMENTATION_PLAN.md#m801-central-publication) identifies the producer at `889feedf`. `git diff --stat 889feedf..b3cddde2 -- mir/` lists only README, DISTRIBUTION and three verification files (`central_bundle.py`, `prepare_candidate.sh`, `test_central_bundle.py`). The M80.4 follow-up changes only Markdown, including GUIDE and GRAPHICS. `git diff 809b9613 -- mir/verification` is empty against the release tooling revision. No library source or build changes separate these revisions. The composite at this integration revision is the source fallback for alpha01. Restore that checkout and use `-Pbmaps.mirMode=composite` if the published dependency becomes unusable. This review covers the delta from `76fd48b9` and uses the earlier mobile results where indicated.

### Dependency direction and rendering ownership

* The eleven public POMs and corresponding Gradle metadata from the verified Central download reference the release group and version for internal edges. External libraries belong to Kotlin, coroutines and Compose. Compose exposes core and the Android runtime pulls in the native artifact. No published edge leads back to Bmaps. A production source search found no Bmaps imports, MBTiles or OpenFreeMap integration in Mir.
* The Bmaps settings select one origin. The application and KMP library conventions apply `app.mir-resolution` to check requested and target coordinates. The [resolution check](../../scripts/check_mir_resolution.gradle) separately inspects resolved Android and Apple graphs. Direct Kotlin imports are confined to the map engine and viewer Lab sources and tests. The package check found no production cycle. [M80.3](../5_IMPLEMENTATION_PLAN.md#m803-public-regression) exercised the host without Mir sources.
* Bmaps owns package readers, provider policy, camera state and map-specific scheduling in `MapRenderer` and `MirTileFrames`. Mir owns projection, layout, picking and rendering. Bmaps uses Mir label layout and history and confirms submitted frames on its platform surfaces. The standalone `MirRenderer` drives its own stream. No `MirTileSurface(` call exists in Bmaps Kotlin sources. These are alternative integrations. The Compose lease guards only its own windows. Mir maintainers must verify mutual exclusion before supporting simultaneous custom and managed hosts. Do not start a second stream for the same view. Keep separate recovery and performance checks until both paths can demonstrate equivalent behavior. The Bmaps renderer team must compare traces before [TS6](MIR_TILE_STREAMING.md#delivery-and-exit-tests). Mir graphics maintainers keep M56 Direct parity outside the bgfx release pending separate approval.

### Consumer experiment

A new JDK 21.0.12.1, Gradle 9.3.1 and Kotlin/JVM 2.4.10 application with an empty Gradle home used Maven Central and only `io.github.besmax.mir:mir-core:0.1.0-alpha01`. The runtime added only stdlib, annotations and coroutines to the JVM library. With no native library, the capability check returned false. In a 640 × 480 drawing two fasteners shared the point (−10000.25, 6024.5). Reversing the layers changed the selected ID to the new top object. An empty pick and a projection round trip also passed. This exercises the plane without a provider, geographic coordinates or UI.

For the final replay use `rootProject.name = "drawing"` in settings, put the probe in `src/main/kotlin/Drawing.kt` and use this build script.

```kotlin
plugins {
    kotlin("jvm") version "2.4.10"
    application
}
repositories { mavenCentral() }
dependencies { implementation("io.github.besmax.mir:mir-core:0.1.0-alpha01") }
application { mainClass.set("DrawingKt") }
```

<details>
<summary>Drawing.kt</summary>

```kotlin
import bes.max.mir.*
import kotlin.math.abs
import bes.max.mir.tiles.*
import kotlinx.coroutines.runBlocking

fun main() {
    check(!mirNativeAvailable())
    runBlocking {
        val limits = TileLimits(1, 1, 2, 1000, 16, 8, 4096, 4096, 4096, 4096, 4096)
        check(openMirRenderer(this, limits) == MirResult.Err(MirError.DriverFailure))
    }
    check(runCatching { MirClusterIndex() }.exceptionOrNull() is IllegalStateException)
    check(decodeVectorFeatures(byteArrayOf(1), listOf("room")) == null)
    val scene = MirScene()
    val icon = SceneImage(1, 1, byteArrayOf(-1, 0, 0, -1))
    val origin = ScenePoint(-10000.25, 6024.5)
    fun pin(id: String) = MarkerLayer("layer-$id", listOf(SceneMarker(id, origin, icon, 24.0)))
    val view = SceneViewport(Camera(origin.x - 6, origin.y + 23, 2.7, 37.0), 640, 480)
    for (ids in listOf(listOf("bolt", "nut"), listOf("nut", "bolt"))) {
        scene.replaceLayers(ids.map(::pin))
        val frame = scene.frame(view)
        check(frame.pick(view.project(origin)) == ids.last())
        check(frame.pick(ScenePoint(10.0, 10.0)) == null)
        val back = view.unproject(view.project(origin))
        check(abs(back.x - origin.x) < 1e-9 && abs(back.y - origin.y) < 1e-9)
    }
    println("Drawing OK")
}
```

</details>

With a populated cache, `gradle --offline clean run dependencies --configuration runtimeClasspath` passed. The selected libraries were mir-core-jvm 0.1.0-alpha01, kotlin-stdlib 2.4.10, annotations 23.0.0 and kotlinx-coroutines-core-jvm 1.11.0 with the matching coroutines BOM.

A second `clean run` with the same Central core JAR (SHA-256 `a5972f3a775136c6f8e4c817b2419de34c9cb3c66cbbbccea4b96d044b74094f`) used different layer and marker IDs, an offset camera, 2.7 pixels per unit and 37° rotation. Picks returned marker IDs and round-trip error stayed below 1e-9 per axis. The [plane client](../../mir/examples/preview/plane/src/jvmMain/kotlin/Plane.kt) missing-library check also passed in the temporary application. `openMirRenderer` returned `DriverFailure`, `MirClusterIndex()` threw `IllegalStateException` and invalid vector input returned null. No linkage error escaped.

[Central metadata](https://repo.maven.apache.org/maven2/io/github/besmax/mir/mir-core/maven-metadata.xml) listed only alpha01 on 2026-12-24. Switching to the current engineering snapshot and back restored the identical Central JAR. Both versions contained 321 identical class files. A deliberately mixed runtime resolved both groups, so consumers must check transitive dependencies too.

For a distinct baseline, export `76fd48b9:mir` and run `:mir-core:publishAllPublicationsToMirLocalRepository` with `-Pmir.mobile=false` and an isolated publication repository. Compile the drawing without the new capability call against both the resulting `bes.max.mir:mir-core:0.1.0-portable-SNAPSHOT` and alpha01. Each compiled client passed on the other runtime alone. The old client also passed after restoring the old runtime. Keeping the alpha01 capability call and substituting the old runtime produced `NoClassDefFoundError` for `MirCapabilities`. Restore compatible client code and dependencies together. This demonstrates a JVM migration for shared APIs. It cannot establish compatibility across public releases or mobile ABIs.

### Disposition of the original risks

| Original priority and risk | Evidence and remaining responsibility |
| --- | --- |
| P0 JVM linkage | Closed for the documented subset by the drawing probe and the native availability guard in tile streaming. Mir maintainers must test missing libraries on each release. |
| P0 mobile host | Closed for the preview by [mobile consumer and recovery checks](../5_IMPLEMENTATION_PLAN.md#m803-public-regression). Mobile maintainers retain [BM-15](../KNOWN_ISSUES.md#bm-15) before stable support and [BM-17](../KNOWN_ISSUES.md#bm-17) before stronger recovery claims. Simulator evidence excludes physical Apple GPU and device signing. |
| P0 redistribution | Closed for this payload by the [inventory](../18_LICENSING_AND_PROVENANCE.md#mir-redistribution-review) and [package checks](../KNOWN_ISSUES.md#bm-14). Release owner rechecks changed dependencies, notices and terms before another publication. |
| P0 hosting and identity | Closed by signed publication and anonymous byte comparison. Release owner checks quotas and credentials per release. |
| P1 stream limits and lifetime | The Compose surface caps upload at 8 MiB. Stream validation limits images to 64 and draws to 10,000, matching the texture cache. The [renderer test](../../mir/mir-core/src/nativeClusterTest/kotlin/bes/max/mir/tiles/RendererReleaseTest.kt) covers equivalent vector declarations. Custom presenters own their upload capacity. Mir maintainers retain reader lifetime and budget tests when admission changes. |
| P1 API exposure and version skew | [Compatibility policy](../../mir/DISTRIBUTION.md#compatibility), ABI references and resolution checks cover the preview. Evaluate a shared Gradle capability for mixed groups. Before the next release Mir maintainers must run source and compiled alpha01 clients on the candidate, test ordering and native matching, then restore the complete pin. |
| P1 separate integrations | Both paths were exercised. Bmaps maintainers monitor [BM-18](../KNOWN_ISSUES.md#bm-18) and [BM-19](../KNOWN_ISSUES.md#bm-19) on repeat runs and require green [hosted CI](../../.github/workflows/ci.yml) on the PR carrying the default switch before merging. It includes composite iOS tests and the published distribution job. |
| P2 scale, packaging and documentation | Mir maintainers should profile offscreen cost and large-coordinate precision before promising large drawing workloads. Measure binary cost before splitting cartography. Keep contributor tooling separate from the [consumer guide](../../mir/GUIDE.md). |

The standalone link check found 301 valid local targets and one incorrect relative path in the packaged `THIRD-PARTY-NOTICES.md`. The [graphics notices](../../mir/sample-assets/third-party/bgfx) are present. Preserve the byte comparison against alpha01. The release owner should correct the navigation link when preparing the next notice baseline. The consumer documentation fixes apply to the source checkout and leave published bytes unchanged.

### Source hosting recommendation

Keep Mir in Bmaps as an independent Gradle build with explicit composite development and published consumption by default. A standalone export passed `gradle --offline -Pmir.checkAbi=true checkKotlinAbi` with cached tools and four pinned graphics archives prepared by `verification/prepare_bgfx.py`. Without those inputs the graphics check stopped as expected. Release preparation still archives the parent wrapper and Dokka script. SCM links, provenance and CI also depend on this repository. A move would add coordination to changes that currently test both consumers together.

Reconsider when maintainer permissions or release cadence need separation. First give Mir independent build tooling and CI, preserve historical source and license links, and rehearse a release and rollback across both repositories. A move requires its own owner decision.
