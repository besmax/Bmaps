---
type: "agent_conventions"
project: "Bmaps"
purpose: "Strict architectural and coding rules for AI agents and human developers."
---

# Project Documentation
Read only the documentation relevant to the current task before making changes. Do not read every file in `docs/` by default. Use targeted searches and relevant sections to establish context; expand reading only when the task affects another area or a referenced contract is needed.

Use the index below. Search headings inside the relevant file.

- [Style](CODE_STYLE.md), [Kotlin change checks](CONTRIBUTING.md#kotlin-change-checks), [contribution and checks](CONTRIBUTING.md), [verification policy](#verification-policy).
- [Vision and product](docs/1_VISION_AND_PRODUCT.md)
- [Architecture](docs/2_ARCHITECTURE.md)
- [Modules](docs/3_MODULES.md)
- [State and UI](docs/4_STATE_AND_UI.md)
- [Implementation plan](docs/5_IMPLEMENTATION_PLAN.md)
- [Contracts and package format](docs/6_CONTRACTS_AND_PACKAGE_FORMAT.md)
- [Feature shell](docs/7_FEATURE_SHELL.md)
- [Provider networking and credentials](docs/8_PROVIDER_NETWORKING_AND_CREDENTIALS.md)
- [Map engine](docs/9_MAP_ENGINE.md)
- [Bmaps design](docs/10_BMAPS_DESIGN.md)
- [Package storage](docs/11_PACKAGE_STORAGE.md)
- [Download pipeline](docs/12_DOWNLOAD_PIPELINE.md)
- [Library and offline viewer](docs/13_LIBRARY_AND_OFFLINE_VIEWER.md)
- [Raster layer composition](docs/14_RASTER_LAYER_COMPOSITION.md)
- [Annotations and GeoJSON](docs/15_ANNOTATIONS_AND_GEOJSON.md)
- [Elevation downloads](docs/16_ELEVATION_DOWNLOADS.md)
- [Elevation reader](docs/17_ELEVATION_READER.md)
- [Licensing and provenance](docs/18_LICENSING_AND_PROVENANCE.md)
- [Package transfer](docs/19_PACKAGE_TRANSFER.md)
- [Current location](docs/20_CURRENT_LOCATION.md)
- [Elevation color layers](docs/21_ELEVATION_COLOR_LAYERS.md)
- [Track mode and telemetry](docs/22_TRACK_MODE_AND_TELEMETRY.md)
- [CI and CD](docs/23_CI_CD.md)
- [Known issues](docs/KNOWN_ISSUES.md)
- [Roadmap](docs/ROADMAP.md)
- [Engineering standards audit and pilot](docs/plans/ENGINEERING_STANDARDS.md)
- [Map object clustering](docs/plans/MAP_OBJECT_CLUSTERING.md)
- [Mir boundary audit](docs/plans/MIR_BOUNDARY_AUDIT.md)
- [Mir distribution audit](docs/plans/MIR_DISTRIBUTION_AUDIT.md)
- [Mir tile streaming](docs/plans/MIR_TILE_STREAMING.md)
- [Native map renderer](docs/plans/NATIVE_MAP_RENDERER.md)
- Mir [setup and API](mir/README.md), [integration](mir/GUIDE.md), [examples](mir/COOKBOOK.md), [graphics](mir/GRAPHICS.md), [mobile](mir/MOBILE.md), [distribution](mir/DISTRIBUTION.md) and [benchmarks](benchmarks/mir/README.md).

For tasks spanning multiple areas, read the relevant sections from each affected area. Discover additional documents with targeted filename or text searches when needed. Reuse context already read in the conversation unless it has changed or needs verification. Update affected documentation when behavior, contracts, or implementation status changes.

Keep this task-to-document guide current as part of the same change that adds, renames, moves, splits, or removes project documentation. Also update the affected rows when a document gains a new responsibility or a task area gets its own implementation document. Before completing documentation work, check that each new or changed task area has an accurate entry here and that referenced paths still exist. Do not leave new documents discoverable only through searches or links in other documents.

Maintain one authoritative description of each contract and update it in place when behavior changes. Architecture documents describe boundaries; the module registry describes ownership/dependencies; feature documents describe detailed behavior and limits. Use section links instead of copying feature update paragraphs across documents. Application phase status belongs in `docs/5_IMPLEMENTATION_PLAN.md`; track-mode status and evidence belong in `docs/22_TRACK_MODE_AND_TELEMETRY.md` section 9. Do not append activity change history or retain superseded activity designs; preserve current constraints, pending work and truthful verification evidence.

Documents under `docs/plans/` describe proposals and implementation approaches; they do not establish completion or override the current architecture and contracts. Use the relevant implementation document, `docs/5_IMPLEMENTATION_PLAN.md`, and source code to establish current behavior. Distinguish source implementation, automated verification, and user-reported device acceptance when updating status; do not mark unperformed builds or tests as passed.

## Verification policy

* The [Bmaps CI workflow](docs/23_CI_CD.md) may automatically run the configured test suites, including test compilation, Android instrumentation and iOS simulator tests, on isolated GitHub-hosted runners. This exception grants no permission to push changes or dispatch remote runs independently.
* Locally, project/application builds, APK assembly, framework linking, app launches and every device/emulator/simulator run belong to the user. Agents must not launch these tasks independently, including device-backed automated suites.
* Locally, agents run only focused automated tests relevant to their change and runnable without a device/emulator/simulator. Compilation required by the selected test task is permitted; separate build/assembly/link tasks remain with the user. For documentation/checker changes, use the Python checks documented in [CONTRIBUTING.md](CONTRIBUTING.md#documentation-maintenance).
* For Kotlin production changes run `python3 -B scripts/check_kotlin_style.py` before committing. Explain new review signals.
* Select the smallest meaningful test scope. Record the exact commands and results, failures or environmental blockers. Do not treat authored tests, syntax checks or historical passing results as verification of current behavior.
* At the end of each task, after focused verification, ask whether the user wants all tests run. Do not start the full suite without that answer. Full automated runs by the agent still exclude device/emulator/simulator tasks; hand those to the user.
* Earlier handoffs assigning automated tests to the user describe the previous policy and do not override this section. Preserve their actual execution evidence without turning unrun checks into passing results.

# Bmaps: AI Agent Core Conventions

## 1. Code Style and Documentation
* For behavior changes, add a failing test first. Preserve existing tests unless the owner approves changes. Review the diff for ownership, cancellation and layer violations.
* Follow [Bmaps code style](CODE_STYLE.md) when writing or reviewing code, comments, documentation and commit messages.
* **Mir public API:** Write English KDoc for every public Kotlin declaration in Mir, including members and properties. Document public C and C++ contracts in English headers. Include tests and working examples for new public capabilities.
* **License Notices:** Preserve original Bmaps license/provenance headers and `NOTICE`. Add the standard header to new original source files using `scripts/license_headers.py --write` after reviewing ownership; check with `scripts/license_headers.py`. Required legal notices are an intentional exception to the minimal-comments rule. Never replace third-party notices or attribute third-party code to the project owner. See `CONTRIBUTING.md` and `docs/18_LICENSING_AND_PROVENANCE.md`.

## 2. Architectural Boundaries
* **Composable Decomposition:** Split large composables into separate logical components. Every list must have its own composable, and each list item must have a separate item composable. Screen entry points resolve ViewModels, observe state and wire events; extracted UI components receive display data and callbacks. Keep small screen-local components in the same file. Extract a separate file only when a component is substantial in size or is used from multiple files. Keep feature-specific components in their owning feature. See `docs/4_STATE_AND_UI.md`.
* **Stable Presentation Models:** Always map Domain/Data models into screen-owned presentation models before exposing display state or passing it to composables. Keep these models in the owning `presentation` package, use only structurally immutable/stable fields and immutable collections (including nested values), and declare truthful Compose `@Immutable`/`@Stable` contracts. Do not wrap an unstable Domain object or ordinary `List`/`Set`/`Map` in an annotated class and claim stability. Pass each child only the display fields it needs so unrelated updates can be skipped. See `docs/4_STATE_AND_UI.md`.
* **Presentation Layer Validation:** Data validation rules must be invoked independently inside the presentation layer (UI/ViewModel). Do not embed data validation logic inside structural business use cases. Use cases must maintain single responsibility.
* **Data Layer Pagination:** Pagination and filtering must be custom-built directly within the data layer (`core:database`). This ensures maximum architectural flexibility for complex filters. Do not use standard generic pagination libraries (e.g., Paging 3).
* **Umbrella Module:** The `:shared` module acts exclusively as an umbrella module to assemble the Metro DI graph and expose platform entry points. It must not contain business logic.
* **Framework Generation:** Do not configure iOS static `.framework` generation in base convention plugins. Framework compilation is strictly reserved for the umbrella `:shared` module to prevent duplicate artifacts and build conflicts.

## 3. Modularity and Build System
* **Build-Logic:** All Gradle configuration must be managed through the `build-logic` composite build using Kotlin DSL convention plugins. Feature and core modules must apply these plugins rather than declaring manual configurations.
* **Dependency Management:** Dependencies must be resolved exclusively via the central Gradle Version Catalog.
* **Module Hierarchy:**
    * `app` depends on `feature`, `domain`, `core`.
    * `feature` depends on `domain`, `core`. Feature modules cannot depend on other feature modules.
    * `domain` depends on `core`.
    * `core` modules are isolated infrastructure. Cross-imports within `core` should be strictly minimized.

## 4. Tech Stack Constraints
* **UI:** Compose Multiplatform for all UI rendering, with one exception approved by the project owner on 2026-10-12: SwiftUI is permitted only for the Apple Watch companion's watchOS UI. This exception does not extend to phone UI.
* **Map Engine:** Mir renders Bmaps maps. Check the rendering ownership guidance in `docs/3_MODULES.md` before adding code to `core:map-engine`. Keep application policies in Bmaps and library APIs independent of Bmaps.
* **Network:** Ktor Client with platform-specific engines, specifically OkHttp for Android and Darwin for iOS.
* **Storage:** Room KMP for primary application metadata; custom SQLite driver for `.mbtiles` read/write operations.
* **DI:** Metro DI (`dev.zacsweers.metro`). Use global scopes and avoid manual dependency passing.
* **File IO:** `kotlinx-io-core` for byte stream manipulation and cross-platform file handling.
