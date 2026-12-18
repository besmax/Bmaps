# Bmaps

Build a layered map before a trip, record your route without a network connection and review it alongside elevation and speed charts. **Bmaps** runs on Android and iOS. Downloaded maps, annotations and recorded activities stay on the device.

This repository contains two projects. **Bmaps** is a Kotlin Multiplatform app with a shared Compose UI. **[Mir](mir/README.md)** is its rendering engine, built with Kotlin and C++. Mir has its own Gradle build and can be used independently of Bmaps.

[Roadmap](docs/ROADMAP.md) · [Implementation status](docs/5_IMPLEMENTATION_PLAN.md) · [Known issues](docs/KNOWN_ISSUES.md) · [Project architecture](docs/2_ARCHITECTURE.md) · [Code style](CODE_STYLE.md) · [Contributing](CONTRIBUTING.md)

## Build your first map

1. In **Your maps**, tap **+**, choose **Build a map**, select a raster source and enter a provider key if required. The [provider catalog](docs/8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) lists available styles and access requirements. Use a source that permits your intended offline use.
2. Select an area, add any aligned layers and choose the zoom levels to save. Optionally add an [OpenTopography elevation dataset](docs/16_ELEVATION_DOWNLOADS.md) with its own API key.
3. Review the size estimate and start the download. The [library](docs/13_LIBRARY_AND_OFFLINE_VIEWER.md) shows progress and lets you pause or restore incomplete maps.
4. Open the saved map offline. Change layer order, visibility and opacity, inspect coordinates and elevation, or generate a [colored relief layer](docs/21_ELEVATION_COLOR_LAYERS.md) from the downloaded DEM.

The [300 MB raster layer limit](docs/6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) is disabled. Plan for working space as well as the final map. Downloads require free space of at least twice the displayed estimate.

## Use maps in the field

- Hold a point to drop a marker, or use the crosshair and enter exact coordinates. Draw lines and areas with live measurements. Search [map objects](docs/15_ANNOTATIONS_AND_GEOJSON.md#object-browser) by name, type or visible area.
- Display coordinates in WGS 84, Pulkovo 1942 or PZ-90.11 where an [offline transformation](docs/9_MAP_ENGINE.md#phase-9-proj-integration--2026-09-29) is available.
- [Record a phone activity](docs/22_TRACK_MODE_AND_TELEMETRY.md#3-map-entry-points-and-layout) with or without a route. Follow your position, pause and resume, or use the recorded path for return guidance.
- Review completed activities with synchronized charts, a map and a timeline. See [BM-01](docs/KNOWN_ISSUES.md#bm-01) for a reported history issue when reusing a recorded route.

## Exchange data

| Format | Import | Export |
| --- | --- | --- |
| [`.bmaps`](docs/19_PACKAGE_TRANSFER.md) | New local copy | Map snapshot including map-owned assets |
| MBTiles | [Supported raster and vector subsets](docs/19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset) | Included in map snapshots |
| GeoJSON | [Map objects](docs/15_ANNOTATIONS_AND_GEOJSON.md#geojson-mapping) | Map objects |
| GPX | [Objects and detailed routes](docs/15_ANNOTATIONS_AND_GEOJSON.md#unified-object-import-and-map-owned-routes) | Recorded paths |
| Activity JSON | Export only | [Telemetry, events and activity metadata](docs/22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) |

Detailed routes belong to the map. Recordings and frozen route snapshots belong to the application and survive deletion of the source map. Export activities separately from map packages. Provider secrets stay on the device.

## Inside Mir

Mir renders raster imagery, online and offline MVT tiles and map objects. For online vectors, choose **Your maps → + → Build a map → OpenFreeMap · Vector → Open map**. Use **Choose area**, draw a rectangle and select **Accept** to [save a vector area](docs/12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas). Tap **High detail** to switch to **Economy** or tap again to restore detail. To try the built-in vector style, choose **Your maps → + → Import map file** and open a [supported MBTiles file](docs/19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset). Dense marker sets use batched drawing and clustering. Selected objects can use Compose for custom visuals, animation and interaction. Bmaps owns offline packages, location and editing policy.

| Explore | Start here |
| --- | --- |
| Build a scene with layers and a camera | [Developer guide](mir/GUIDE.md) and [examples](mir/COOKBOOK.md) |
| Follow a frame from Kotlin to the GPU | [Graphics architecture](mir/GRAPHICS.md) and [Bmaps integration](docs/9_MAP_ENGINE.md#raster-api-and-engine-limits) |
| Inspect performance experiments | [Benchmarks and reproduction steps](benchmarks/mir/README.md), including the 100,000-object workload |
| Try the diagnostic scenes | [Mir Lab build instructions](docs/9_MAP_ENGINE.md#mir-lab-offline-comparison). Standard builds omit the lab and its sample data. |

## An experiment in agent-led development

The project explores how far a developer can take a mobile app by directing coding agents. The maintainer defines the product, sets constraints and evaluates builds. Agents plan and implement changes, write tests and review patches. The [working agreements](AGENTS.md), [Mir implementation plan and decision log](docs/plans/NATIVE_MAP_RENDERER.md) and [recorded results](docs/5_IMPLEMENTATION_PLAN.md#mir-integration-and-stability) document that process.

One example is the [graphics backend experiment](benchmarks/mir/graphics/honor-vulkan-m61.json). We compared a direct Vulkan implementation against bgfx on the same device. The results informed the decision to keep bgfx as the default and pause further work on the direct backend.

## Development

The [module registry](docs/3_MODULES.md) describes the native hosts, the `shared` Metro graph and iOS framework, the shell, constructor, library and viewer features, and the providers, map-builder and activity domains. Shared infrastructure lives in `core`. Gradle conventions live in `build-logic` and use the [version catalog](gradle/libs.versions.toml).

Android requires API 30 or newer. Install the SDK and NDK versions from the catalog. The iOS deployment target is 18.2. Apple Watch support consists of protocol definitions and feasibility probes only. See [release infrastructure](docs/5_IMPLEMENTATION_PLAN.md#release-infrastructure) before distributing builds.

## Build and run

Local project builds and local device runs belong to the user. Agents run focused tests without devices and ask before a full test run; see the [verification policy](AGENTS.md#verification-policy). Documentation changes use the [local documentation checks](CONTRIBUTING.md#documentation-maintenance), also run in CI.

Use JDK 21 and Python 3.11 or newer. Install the Android SDK and NDK versions in both [Bmaps](gradle/libs.versions.toml) and [Mir](mir/gradle/libs.versions.toml) catalogs, including SDK CMake 3.22.1 with Ninja. Set `ANDROID_HOME` or configure `sdk.dir` in both builds as explained in [Android Studio sync](mir/MOBILE.md#android-studio-sync).

Before the first IDE sync or native build, fetch and verify the pinned graphics sources. The raster renderer includes precompiled shaders.

```sh
python3 -B scripts/ci/prepare_mir.py
```

Use Android Studio with the configured JDK/Android SDK to run `androidApp`, or build its APK:

```sh
./gradlew :androidApp:assembleDebug
```

On macOS, open `iosApp/iosApp.xcodeproj` in Xcode, choose a simulator or provisioned device, and run the `iosApp` scheme. Its build phase compiles and embeds the shared framework. To verify framework linking directly:

```sh
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64
```

## Checks

[Bmaps CI](docs/23_CI_CD.md) runs documentation, host and native DEM checks on draft pull requests to `main`. Ready pull requests and manual runs also exercise the Android emulator and iOS simulator. See [workflow runs](https://github.com/besmax/Bmaps/actions/workflows/ci.yml) for results.

Follow [AGENTS.md](AGENTS.md#verification-policy) and the [documentation checks](CONTRIBUTING.md#documentation-maintenance). The [recorded results](docs/5_IMPLEMENTATION_PLAN.md#recorded-results) include focused Gradle commands and links to known test failures.

## License and attribution

Copyright © 2026 Maksim Bespalov. Canonical project: <https://github.com/besmax/Bmaps>.

Original Bmaps material is available under [PolyForm Noncommercial 1.0.0](LICENSE). When distributing any part of the software, preserve the [required notices](NOTICE) and provide the license text or URL. Include the applicable notices when reusing source fragments. Third-party material retains its [own licenses](THIRD-PARTY-NOTICES.md).

For uses outside the public license's permissions, contact **bespalov.m.9@gmail.com**. Additional permissions and fees are agreed individually in a separate written agreement; see [commercial licensing requests](COMMERCIAL-LICENSE.md). Uses already permitted by the public license require no separate agreement. This is source-available software with noncommercial restrictions.

See [contribution requirements](CONTRIBUTING.md) and [provenance and release-signing guidance](docs/18_LICENSING_AND_PROVENANCE.md). Run `python3 scripts/license_headers.py` to check source notices and packaged license documents.
