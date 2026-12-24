---
type: "module_registry"
project: "Bmaps"
purpose: "Maintain a live index of all project modules, their strict responsibilities, and layer classifications."
---

# Bmaps: Module Registry

This document serves as the single source of truth for the project's module topography. Before creating a new module or adding a dependency, agents must consult this registry to ensure architectural compliance. Current application phase status belongs to [document 5](5_IMPLEMENTATION_PLAN.md#current-implementation-status); activity implementation and verification status belongs to [document 22](22_TRACK_MODE_AND_TELEMETRY.md#9-current-state-and-evidence). This registry records ownership and dependencies, not parallel phase histories.

## Native application hosts

* **`:androidApp`**
    * **Responsibility:** Native Android application host, application lifecycle entry points and platform packaging; delegates shared UI and DI graph assembly to `:shared`.
    * **Build:** `app.android.application` pins the packaging NDK to the catalog's `android-ndk`, matching PROJ and libtiff so AGP can strip debug symbols from packaged JNI libraries, and owns release code/resource optimization. Release settings and artifact verification are described in the [signed release procedure](18_LICENSING_AND_PROVENANCE.md#signed-release-procedure).

`iosApp` is the native Xcode host, not a registered Gradle module. The module entries below enumerate Gradle projects declared by settings.gradle.kts.

## Mir composite build

In explicit composite mode the root settings substitute the catalog coordinates for `mir-core`, `mir-compose`, `mir-android-native` and `mir-test-support` from the [independent Mir build](../mir/README.md#connecting-mir). Standalone and composite builds use the same defaults under any inclusion name. Mir owns its catalog and convention plugins. [Maven mode](9_MAP_ENGINE.md#bmaps-with-maven-artifacts) omits this composite.

`app.mir-renderer` connects `:core:map-engine` to `mir-core` and `mir-compose`. Android gets the native AAR through Mir’s Android runtime variant. The iOS cinterop embeds the native archives and supplies renderer link options. Only `:shared` creates the Bmaps application framework. See [mobile targets and linkage](../mir/MOBILE.md) and [renderer setup](9_MAP_ENGINE.md#mir-renderer).

Debug and release builds use Mir without renderer flags. The map adapter rejects disabled mobile, renderer or Compose capabilities when resolving Mir dependencies. The standalone library can still use its reduced profiles. `-Pmir.lab=true` selects the optional viewer entry point, tests and media. Ordinary builds select `noLab` and exclude those assets.

The optional link check adds `mir-core` directly to the iOS source set of `:shared` for one invocation. A separate dynamic framework exports the dependency and forces the probe and bgfx entry points to resolve against the embedded archives. This check requires sample code. Use JDK 21, [prepared graphics sources](../mir/GRAPHICS.md#pinned-inputs), CMake and Ninja.

```sh
./gradlew -Pmir.linkSmoke=true -Pmir.mobile=true -Pmir.samples=true :shared:linkMirLinkSmokeReleaseFrameworkIosSimulatorArm64 --offline --console=plain --no-configuration-cache --max-workers=3 --no-daemon
python3 -B mir/verification/check_shared_bgfx_link.py --require-m21 shared/build/bin/iosSimulatorArm64/mirLinkSmokeReleaseFramework/SharedMirLinkSmoke.framework
```

## 1. Umbrella Layer
* **`:shared`**
    * **Responsibility:** The root aggregator. Assembles the Metro DI graph, connects interfaces to implementations, and exposes the root UI targets.
    * **Constraints:** Must contain ZERO presentation, domain, or data logic. Only this module is allowed to configure iOS `.framework` generation.

## 2. Feature Layer (Presentation & UI)
Modules containing Compose Multiplatform screens, ViewModels, and presentation-layer validation logic.
* **`feature:shell`**
    * **Responsibility:** Application chrome, theme selection/application, and a responsive Settings screen with its own ViewModel and independent immediate persistence. Platform presentation adapters read the installed app version code for the About/licensing card. Accepts content/navigation callbacks from `:shared`; never imports other features. Visual theme definitions come from `core:ui`. Theme preferences use `core:datastore` and ViewModel injection uses `core:di`.
* **`feature:constructor`**
    * **Phase 3C:** Online map presentation, source/style selection, presentation validation, loading/error/retry state, attribution, and a separate dialog-scoped credentials ViewModel. Uses `core:ui`, `domain:providers`, `core:map-engine`, `core:location`, `core:datastore`, and `core:di`.
    * **Responsibility:** UI for the map builder. Handles user interaction for bounding box selection, continuous zoom range selection, layer ordering and visibility, and initiating the download process.
* **`feature:library`**
    * **Responsibility:** Home UI for local packages, constructor FAB, search/status/favourite filters, incremental loading, details, avatar preferences, and confirmed deletion. Retains download progress and recovery actions. Map details own a cancellable full-verification ViewModel and result display. Phase 10 adds native package import/sharing through a separate transfer ViewModel.
* **`feature:viewer`**
    * Only [Mir Lab](9_MAP_ENGINE.md#mir-lab-offline-comparison) adds a direct `mir-core` dependency for the diagnostic scene and its planar cluster index. The ordinary viewer uses `core:map-engine`.
    * **Responsibility:** The offline map rendering screen. Phase 6 owns package sessions, regional raster configuration, exact-level selection, lifecycle viewport retention, details, and favourite/avatar editing. Depends on `domain:map-builder`, `domain:activity`, `core:map-engine`, `core:location`, `core:ui`, and `core:di`. Phase 7 owns raster layer composition. Phase 8 adds a separate annotation editor, kind-specific layer managers, SVG marker icons, Undo, GeoJSON controls, and presentation-only clustering for nearby markers, small lines, and polygons. Phase 9 adds a separate map-position ViewModel, saved coordinate formatting and package-owned DEM sampling for the bottom center readout. `MapObjectsViewModel` owns confirmed mixed GPX/GeoJSON import, package-filtered route paging and bounded immutable previews; `AnnotationFileViewModel` owns outbound annotation GeoJSON. `TrackViewModel` owns the start-settings dialog, map position picker and dedicated tracking controls/camera/overlays; the application session retains recording ownership. History/review ViewModels own paginated activity lists, source-aware charts, synchronized map/time selection and package-free viewing, plus share/export UI. Dedicated `activity.ui.ActivityListScreen` and `activity.ui.ActivityDetailsScreen` compose completed history, map/statistics and telemetry; the shell owns the library top-bar entry callback.

### Feature package organization

Feature roots are `bes.max.bmaps.feature.<module>`. Packages always group code by capability, then by role: `ui` owns screens, dialogs, components and Compose effects; `presentation` owns ViewModels, their state/events, validation and presentation calculations. There are no root-level `ui` or `presentation` packages. Main map screens belong to `map`, the library list to `catalog`, and shell composition to `navigation`. State and event types remain next to their owning ViewModel. Create role subpackages only where code exists. Packages are organizational boundaries within the existing module; they do not introduce dependencies between features or change ViewModel ownership.

| Module | Capability packages relative to the feature root |
| --- | --- |
| `constructor` | `map.ui`, `map.presentation`, `map.fixture`; `selection.ui`, `selection.presentation`; `download.ui`, `download.presentation`; `credentials.ui`, `credentials.presentation`; `location.ui` |
| `library` | `catalog.ui`, `catalog.presentation`, `transfer.presentation` |
| `shell` | `navigation.ui`, `navigation.presentation`; `settings.ui`, `settings.presentation`; `about.ui` |
| `viewer` | `map.ui`, `map.presentation`; `annotations.ui`, `annotations.ui.icons`, `annotations.presentation`; `elevation.ui`, `elevation.presentation`; `position.ui`, `position.presentation`; `location.ui`; `activity.ui`, `activity.presentation` |

`map.fixture` contains the constructor's sample tile source; its Compose widget and ViewModel belong to `map.ui` and `map.presentation`. Viewer annotation icons retain the existing SVG catalog and rendering helpers in `annotations.ui.icons`. Platform notification-permission adapters share `constructor.download.ui` with their common declaration; app-version adapters share `shell.about.ui`. Tests use the package of the subject under test, importing other capabilities explicitly when needed. Generated Compose resource namespaces remain unchanged.

`domain:map-builder` also owns `AnnotationElevationResolver`, which fills unknown vertex heights from the package DEM before editor commits.

`CalloutLocationViewModel` belongs to `viewer.annotations.presentation` and owns package-local height lookup and angular-format state for object callouts; callout UI stays in `viewer.annotations.ui`.

The umbrella imports screen entry points from their owning UI packages: `constructor.map.ui.ConstructorScreen`, `constructor.map.ui.FullScreenMap`, `constructor.download.ui.MapSaveSettingsContent`, `constructor.credentials.ui.ProviderCredentialsContent`, `library.catalog.ui.LibraryScreen`, `shell.navigation.ui.AppShell`, `shell.settings.ui.SettingsScreen`, and `viewer.map.ui.ViewerScreen`.

## 3. Domain Layer (Business Logic & Contracts)
Modules containing pure use cases, models, and interface contracts.
* **`domain:activity`**
    * **Responsibility:** Segmented route/activity/telemetry contracts, frozen planned/return snapshots, independent validation, repository adapters, phone recording/statistics/lifecycle and platform background bridges, full-geometry indexing/matching, progress/gaps/alerts, idempotent derivation, and streamed GPX/JSON export. User routes are map-owned; activity recordings/snapshots are independent. Wearable DTOs exist; the production watch target is absent. Domain values are not Compose-stable display models. Detailed contracts: [document 22](22_TRACK_MODE_AND_TELEMETRY.md#8-architecture-constraints).
    * **Dependencies:** `core:map-engine` for renderer-independent coordinates; `core:storage` and `core:database` primitive APIs for repository adapters; `core:di` for application scope and `core:location` for shared phone fixes. Serialization, coroutines, immutable collections, kotlinx-io and XMLUtil resolve through the catalog. Android native hosting uses catalog-managed AndroidX core; iOS uses system Core Location/UIKit. No feature, platform HealthKit, or renderer implementation imports. Applies `app.android.library`, `app.serialization`, and `app.di`; no iOS framework generation.
    * **Integration:** The umbrella binds repositories, clock and the phone session and exposes native service entry points. Viewer activity/history UI is implemented; Apple Watch code is limited to protocol definitions and probes. Verification state is maintained only in document 22.
    * **Packages:** Under `bes.max.bmaps.domain.activity`, `model` owns shared activity/route/telemetry values, typed results and independent validation; `recording` owns session contracts, lifecycle/statistics, clocks and native recording hosts; `navigation` owns matching/indexing, progress/alerts and recorded return; `route` owns bounded previews and route adaptation; `repository` owns repository/query/commit contracts and local storage adapters; `exchange` owns streamed GPX parsing and GPX/JSON export; `wearable` owns wearable DTOs and validation. Platform implementations and tests use the package of their subject. These packages remain inside the existing module.
* **`domain:providers`**
    * **Responsibility:** Provider/style identities, extensible provider definitions, endpoint and credential-reference contracts, configuration, attribution, and online/offline capabilities. Includes the provider registry, URL builders, and online tile-source adapter. Provider policy remains here; raw HTTP execution belongs to `core:network`. Also owns OpenTopography dataset identities, request constraints/estimates, credential resolution, and the streaming elevation provider adapter.
    * **Dependencies:** `core:map-engine` for renderer-independent geometry and tile contracts; `core:network` for bounded HTTP, `core:datastore` for encrypted credentials, and `core:di` for Metro contributions.
* **`domain:map-builder`**
    * **Responsibility:** Offline build planning and execution contracts, versioned package manifests, size policy, lifecycle, library/open/delete contracts, and failures/progress. Owns annotation geometry, validation rules, GeoJSON mapping, GPX import, and repository contracts. Catalog-pinned XMLUtil core supplies common XML parsing for GPX on Android/iOS. Elevation asset download selection, failures, and package completion are implemented; Phase 9 adds package-owned elevation sampling and typed availability results; Phase 10 adds stream-based package transfer contracts and snapshot/import orchestration.
    * **Dependencies:** `domain:providers` for source identities/configuration and `core:map-engine` for geometry/tile contracts. Phase 4 adds `core:storage`, `core:mbtiles`, `core:database`, and `core:di` for the package repository adapter. The domain-to-domain dependency is one-way; providers do not depend on map-builder.
    * **Implementation ownership:** `LocalPackageRepository` also implements the core `PackageRouteStore` interface for locked/CAS map-route asset IO and package deletion protection; route semantics remain in `domain:activity`. Domain adapters implement domain repositories using lower-level core APIs; core modules never import domain contracts. Metro bindings are assembled in `:shared`. Phase 4 implements persistence and reconciliation through `LocalPackageRepository`; Phase 5 adds streaming tile planning, durable execution, Android WorkManager and iOS BGProcessingTask adapters. The constructor owns submission validation; the library owns list/progress/recovery presentation. `core:map-engine` exposes raster dimension validation without renderer types. See `12_DOWNLOAD_PIPELINE.md`.
    * **Packages:** Under `bes.max.bmaps.domain.mapbuilder`, `model` owns package/manifest values and typed results; `download` owns build contracts, coverage/planning, estimates, execution and native download scheduling; `repository` owns package access/verification contracts, local storage/session adapters, manifest validation and map-route asset handling; `annotations` owns object models, validation, GeoJSON/GPX mapping and pre-save height resolution; `elevation` owns DEM availability, download envelopes, TIFF header checks and diagnostics; `elevation.relief` owns color-layer options, sampling, generation and native generation scheduling; `transfer` owns `.bmaps`/MBTiles transfer contracts and stream helpers. Tests and platform implementations use their subject's package. Generated Android resource namespaces remain unchanged.

## 4. Core Layer (Infrastructure, Shared UI & Data)
* **`:core:location`**
    * **Responsibility:** Renderer-independent native location streams, shared map/recorder subscription distribution, foreground permission launchers and location widget lifecycle attachment. Background sensor policy is requested by the domain-owned recorder; core has no domain imports. Android uses internal GPS and available native fused/network providers, supplemented by Google Fused Location Provider when Google Play services are available. Latest fixes are retained per source and selected by acquisition age and reported accuracy, with periodic expiry/fallback selection and severe GPS/fused-versus-network disagreement protection. Native subscriptions remain active independently of Google availability or acquisition failures; the catalog-pinned Google SDK is an Android-only implementation dependency. iOS uses Core Location. Fixes include WGS 84 coordinates, horizontal accuracy, epoch/native uptime, provider, optional speed/speed accuracy, course and altitude/vertical accuracy.
    * **Constraints:** No domain, feature, or renderer dependencies. Collection owns native updates and cancellation releases listeners/delegates. Feature map ViewModels own camera decisions; the domain session requests background recording policy. Navigator follow/free presentation is viewer-owned.
    * **Build:** Existing Android, Compose Multiplatform, and DI convention plugins with catalog dependencies. Metro contributes the platform service and unscoped widget ViewModel; no iOS framework.

* **`:core:sharing`**
    * **Responsibility:** Native document picker/share adapters, transient document access, bounded temporary export files, and expiry cleanup. Compose launchers contain only platform presentation machinery; feature ViewModels own transfer state. Depends on `core:di`, Compose, coroutines, and kotlinx-io; no domain dependencies.
    * **Build:** Existing Android, Compose Multiplatform, and DI convention plugins; platform dependencies come from the central catalog.

Isolated infrastructure modules. Cross-dependencies within this layer must be minimized.
* **`core:ui`**
    * **Responsibility:** Shared Compose Multiplatform visual infrastructure: `BmapsTheme`, palette, typography, shapes, bundled fonts/license, and reusable components such as `MapIconButton` with shared `MapIcons`.
    * **Constraints:** Depends on Compose and resources only; no feature, domain, renderer, persistence, or DI dependencies. Components accept display values and callbacks; feature ViewModels own behavior and validation. Feature-specific components remain in their owning feature.
    * **Build:** Applies `app.android.library` and `app.compose.multiplatform`; does not generate an iOS framework.
* **`core:network`**
    * **Responsibility:** Ktor HTTP client configuration, interceptors, timeouts, and bounded raw byte downloading capabilities. Depends on `core:di` for application-scoped client bindings; knows nothing about providers.
* **`core:database`**
    * **Responsibility:** Main application database (Room KMP) for metadata (e.g., saved projects, history).
    * **Constraints:** Custom pagination and complex filtering must be implemented directly here. Do not use Paging 3.
    * **Phase 4:** Room package/job schema, typed core records, transactional checkpoints, and filter-bound keyset pagination. Phase 6 adds a migrated package preference table, favourite filtering, and preference-aware observations. Depends only on `core:di` for application scope; persistence tooling is in `app.persistence`.
    * **Activity catalogs:** Schema 4 defines independent activity/route catalog projection tables, custom filtering/keyset queries, and a non-destructive 3-to-4 migration. Raw geometry/telemetry stays outside Room. Package-route catalog rows are rebuilt from map assets and removed on package deletion; independent activity projections remain.
* **`core:mbtiles`**
    * **Responsibility:** Specialized SQLite driver logic to dynamically read/write tile blobs to `.mbtiles` files on the device filesystem.
    * **Phase 4:** Custom bundled-SQLite adapter, XYZ/TMS conversion, bounded atomic tile/failure batches, integrity checks, and serialized handle access. No core-to-core dependencies. Phase 10 adds bounded standalone tile iteration and verified package identity rebinding.
* **`core:datastore`**
    * **Responsibility:** KMP DataStore implementation for persisting user preferences and system flags (e.g., default coordinate system, theme), and encrypted provider credentials. Platform encryption keys remain in Android Keystore or iOS Keychain.
    * **Dependencies:** `core:di` for application scope and Metro contributions. Platform DataStore construction remains here; platform entry points supply Android application context through the umbrella graph.
* **`core:storage`**
    * **Responsibility:** Cross-platform file system management (`kotlinx-io-core`). Handles directory creation, `.mbtiles` packaging, DEM matrix file parsing, and I/O for sharing/importing, Phase 8 owns package-local annotation SQLite access; GeoJSON semantic mapping belongs to `domain:map-builder`.
    * **Phase 4:** Private staging/final directories, bounded streaming, synchronization, capacity/size checks, path safety, and cleanup. Depends on `core:di` for platform location bindings and the catalog-pinned bundled SQLite driver for annotation databases. Bounded streamed DEM writes, temporary-file cleanup, and atomic asset commits are implemented. Phase 9 integrates DEM reader lifetime with package sessions in the domain adapter; Phase 10 adds bounded framed transfer IO, SHA-256, and SQLite snapshots.
    * **Activity storage:** Application-root activity/route SQLite stores, primitive row APIs, serialized transactions, schema/version checks, journal recovery, capacity checks, symlink rejection, checkpoints, deletion tombstones, and secure deletion. Private immutable navigation snapshots belong to activity SQLite schema 1; the route SQLite schema is also 1. No domain dependency or recording policy. Independent recording/snapshot stores stay outside package inventories; map-owned route assets participate in package inventory/accounting through PackageRouteStore.
    * **Phase 9 reader spike:** Owns the common DEM API and serialized reader sessions. Android depends on `core:tiff-native`; iOS embeds the same C wrapper and libtiff through cinterop. No renderer or domain dependencies are introduced.
* **`core:tiff-native`**
    * **Responsibility:** Internal libtiff C wrapper and Android JNI packaging. A standalone Android library is required because the Android KMP plugin does not support `externalNativeBuild`. The C sources are also compiled for iOS by the storage convention plugin. No business logic, DI graph, or iOS framework is defined here.
    * **Build:** `app.tiff.android` and `app.tiff.ios` own native configuration; `app.tiff.source` resolves the checksum-pinned source archive from the central catalog. Only required lossless DEM codecs are enabled.
* **`core:proj-native`**
    * **Responsibility:** Internal PROJ C wrapper and Android JNI library. The same sources are embedded through iOS cinterop in `core:map-engine`. Bundles the matching PROJ database and an independently namespaced SQLite amalgamation; no framework, UI, or domain logic.
    * **Build:** `app.proj.source`, `app.proj.android`, and `app.proj.ios` convention plugins own pinned source extraction, native compilation, and resource embedding.
* **`core:map-engine`**
    * **Responsibility:** Integrates Mir and encapsulates geospatial mathematics, bounding box calculations, and coordinate system transformations, including WGS 84 EPSG:4326, Pulkovo 1942 EPSG:4284, and PZ-90.11 EPSG:9475 via PROJ.
    * **Packages.** The root `mapengine` package contains the shared map, coordinate and tile contracts. `integration` owns the map entry points, renderer orchestration and callouts. `projection` adapts PROJ. `camera` handles viewport projections and gestures. `tiles` owns source sessions, coverage and preparation. `vector` maps feature data and style settings to Mir. `overlay` adapts markers and paths. `terrain` prepares height fields and buildings. `graphics` provides image and frame primitives, effects and submission tracking. `render` connects frame assembly and platform surfaces. `metrics` collects measurements. `diagnostics` supplies optional previews. The [package check](../scripts/engine_dependencies.py) covers production source sets. These packages share one Gradle module.
    * **Rendering ownership.** For a new operation, first identify the inputs a second Mir client would have. Algorithms that need only geometry, textures, projection or style parameters belong in Mir. Source attribute mapping, user preferences and session lifetime belong in Bmaps. For example, Mir places and picks icons while Bmaps activates the POI layer at the selected scale. Mir also owns road joining, label placement and priority history, rectangular overlay projection, quad tests and ring extrusion. Bmaps supplies the pose and content keys, font sizes, source attributes, terrain samples and colors. The renderer owns confirmation tokens and exposes accepted projections to Lab. The current [vector contract](9_MAP_ENGINE.md#vector-diagnostics-and-inspection) describes that integration.
    * **Phase 9:** Owns the PROJ adapter behind the transformation contract. Native packaging uses Android JNI/iOS cinterop and convention plugins, catalog-pinned sources, embedded `proj.db`, and an isolated SQLite amalgamation. Only grid-free offline operations are eligible.
    * **Rendering.** Owns the [Mir adapter](9_MAP_ENGINE.md#mir-renderer), camera and interaction APIs, source-session cleanup, Web Mercator/XYZ mathematics and regional tile-pyramid configuration. Platform source sets attach the Android and iOS surfaces. Mir owns the graphics bindings.
    * **Contract ownership.** Coordinates, CRS identifiers, bounds, tile keys, content descriptors and tile-source/transform interfaces remain independent of native graphics types. Tile matrix enumeration belongs to `domain:map-builder`. Reusable coordinate mathematics belongs here.
* **`core:di`**
    * **Responsibility:** Global abstractions and scopes for Metro DI.
    * **ViewModel integration:** Owns the Metro ViewModel factory binding. This factory creates unscoped ViewModels; navigation entries and native root owners control their lifetime, independently of application-scoped services.

## 5. Adding a New Module
When a new module is required:
1. Identify the correct layer (`feature`, `domain`, `core`).
2. Create the directory structure using the `build-logic` convention plugins.
3. Update this `3_MODULES.md` file immediately with the new module's name, responsibility, and constraints.

## Generated elevation layers — 2026-10-09

No new module is introduced. `domain:map-builder` owns generation contracts/orchestration, durable job state, platform scheduling, final package commit and size updates. `core:storage` owns batch DEM/native access and job-file infrastructure; `core:map-engine` owns native PNG encoding. `feature:viewer` owns progress and a separately scoped settings ViewModel. `shared` only wires scheduler startup and the Android worker factory. See `21_ELEVATION_COLOR_LAYERS.md` for the generation contract.
