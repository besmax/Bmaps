# Mir · Interactive graphics in Bmaps

**[Mir](mir/README.md)** is a Kotlin Multiplatform rendering engine for an unbounded 2D plane. Use it to explore a large image, pick objects on a floor plan or fly over a tiled landscape. A C++ core handles native rendering, bgfx drives mobile graphics, and the Kotlin API integrates with Compose Multiplatform.

**Bmaps** is an Android and iOS mapping app built with Mir. Use the regular app to see how the engine handles offline maps and recorded routes. Open **Mir Lab** to change one rendering option at a time and compare the results on your device.

[Maps](#maps-in-bmaps) · [Animated markers](#animated-markers-and-photos) · [Try Mir Lab](#try-mir-lab) · [Watch the demos](#rendering-gallery) · [Use Mir in your project](#use-mir-in-your-project)

## Maps in Bmaps

Mir draws streets, buildings and labels from vector tiles, blends raster layers and projects geometry onto terrain. Bmaps connects the renderer to tile providers and stores the maps you take offline.

| [Buildings · 6 s](docs/media/mir/city.mp4) | [Terrain lighting · 6 s](docs/media/mir/terrain.mp4) |
| --- | --- |
| [![Extruded buildings, street labels and points of interest by the San Francisco waterfront](docs/media/mir/city.jpg)](docs/media/mir/city.mp4) | [![Relief and streets in the Inn valley north of central Innsbruck](docs/media/mir/terrain.jpg)](docs/media/mir/terrain.mp4) |
| **San Francisco.** Select **Buildings** and tilt the camera. Pan across the waterfront to see how footprints rise from the ground and labels move across the screen. | **Innsbruck.** Select **Terrain** and move **Terrain sun** to change the light across the slopes. Add a GPX route to the scene and choose **Flyover → Replay** to follow it. |

Both clips were recorded in Mir Lab on an Android emulator with locally prepared data. To reproduce them with your own area, [pack vector and elevation tiles](docs/9_MAP_ENGINE.md#innsbruck-field-scene) before building Lab. To try the effects immediately, select **Map only** on Blue Marble and use the [built-in previews](docs/9_MAP_ENGINE.md#composition-preview).

### Try a map in the standard app

1. **Explore a city.** Open **Your maps → + → Build a map → OpenFreeMap · Vector → Open map**. Zoom in until buildings and street names appear. Toggle **Night** to restyle the same streets. Pan across a busy junction in **High detail** and **Economy** to compare [how many tiles Mir draws at full detail](docs/9_MAP_ENGINE.md#online-vector-detail).
2. **Take it offline.** Tap **Choose area**, draw a rectangle, tap **Accept**, choose zoom levels and tap **Download map**. Once the [download](docs/12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas) finishes, disconnect and reopen the map from **Your maps**. With automatic level selection, zoom past the highest saved level. Mir can redraw the same geometry up to three levels closer without requesting more data.
3. **Compare raster layers.** Start a separate raster map. After selecting an area, use **Add provider layer** to pair a street map with compatible aerial imagery. Download it, open **Layers** and move the street map above the imagery. Lower its opacity to line up roads with rooftops. **Cancel** restores the saved [layer settings](docs/14_RASTER_LAYER_COMPOSITION.md).

Check [provider permissions and keys](docs/8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) before downloading. Allow at least twice the estimated size in free storage.

**Map credits.** Blue Marble imagery by NASA Earth Observatory and Reto Stöckli, NASA Goddard Space Flight Center ([source](feature/viewer/src/mirLab/composeResources/files/lab/credits.txt)). City scenes use [OpenFreeMap](https://openfreemap.org/), © [OpenMapTiles](https://openmaptiles.org/) and © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), with [Mapzen Terrain Tiles and source credits](https://github.com/tilezen/joerd/blob/master/docs/attribution.md).

## Tracks at scale

![A cursor follows a dashed route across the Atlantic, Africa and Asia. The stroke changes from blue to orange with distance.](docs/media/mir/track.gif)

**One million input vertices.** The line follows a synthetic route over NASA Blue Marble. Mir simplifies the visible geometry as the camera moves. The gradient follows distance along the original path. In Lab, select **All markers → Track**, choose **Vertices → 1000000**, then enable **Distance gradient** and **Moving dashes**. Toggle **Adaptive detail** and zoom into a bend to [inspect the trade-off](docs/9_MAP_ENGINE.md#track-gradient-preview).

## Animated markers and photos

A marker can show live progress or hold a whole photo album. In Mir Lab, Mir keeps each marker anchored as you pan. Compose draws the animated card and opens a swipeable gallery when you tap a photo group.

| [Live progress · 5 s](docs/media/mir/pulse.mp4) | [Four photos in one marker · 11 s](docs/media/mir/gallery.mp4) |
| --- | --- |
| [![The ring and progress bar on a Pulse card animate as the map moves across North Africa.](docs/media/mir/pulse.gif)](docs/media/mir/pulse.mp4) | [![A four-photo grid opens into a gallery. Swipe from Grand Canyon to Mount Rainier, Yosemite and Yellowstone.](docs/media/mir/gallery.gif)](docs/media/mir/gallery.mp4) |

In [Mir Lab](#try-mir-lab), choose **Blue Marble → All markers**, set the count to **100**, keep **Hybrid markers** and tap **Reset**. Drag the map, then tap the four-photo grid near the center and swipe through the images. Switch to **Photo groups** to compare stacks, fans and grids. See [how Bmaps builds the gallery](feature/viewer/src/mirLab/kotlin/bes/max/bmaps/feature/viewer/lab/MirLabArtwork.kt) and [how to use photos as markers in Mir](mir/GUIDE.md#markers).

**[Photo credits](feature/viewer/src/mirLab/composeResources/files/lab/credits.txt).** Cropped and resized from Grand Canyon by Michael Quinn, National Park Service, and Yosemite by Tim Wilson (both [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/)), Mount Rainier by Vulturesong (CC0) and Yellowstone by Jan Kronsell (public domain).

## Try Mir Lab

The Lab build includes a world map, photos and an interactive tour. The Blue Marble examples work offline without provider keys. Standard builds omit the Lab entry and sample assets. Both profiles use the same application ID, so installing one can replace the other.

1. Follow the [build prerequisites](#build-and-run). On Android, connect a device or start an emulator and run `./gradlew -Pmir.lab=true :androidApp:installDebug`. On iOS, set `BMAPS_MIR_LAB=true` in the Xcode build settings and run the `iosApp` scheme. See [profile selection](docs/9_MAP_ENGINE.md#mir-lab-offline-comparison) for details.
2. Open **Your maps → Mir Lab · Map diagnostics**. Keep **Blue Marble** selected. Choose **Dense points** from **All markers**, leave **Hybrid markers** selected and tap **Split**.
3. Drag either pane. Both follow the same camera. Compare the GPU pins with live Compose markers. Open **Stats** to check how many objects each pane admitted.

[![Mir Lab showing Hybrid pins on the left and Compose markers on the right, with both cameras over West Africa.](docs/media/mir/split.jpg)](docs/media/mir/split.mp4)

[Watch the split view · 5 s](docs/media/mir/split.mp4) · [Marker modes and limits](docs/9_MAP_ENGINE.md#mir-lab-offline-comparison)

For a performance comparison, return to **Single** and run the 50-second workload. Record the device, refresh rate, marker mode and admitted count. The report measures Compose frame intervals. For display timing and comparisons on physical devices, see the [benchmark results](benchmarks/mir/README.md).

## Rendering gallery

Both demos use the bundled Blue Marble map. Select a picture to watch the recording.

| [Marker clusters · 6 s](docs/media/mir/group.mp4) | [Comparison lens · 6 s](docs/media/mir/lens.mp4) |
| --- | --- |
| [![Numbered clusters over a vector grid on Blue Marble](docs/media/mir/group.jpg)](docs/media/mir/group.mp4) | [![A circular lens magnifies a tinted copy of the map over the Mediterranean](docs/media/mir/lens.jpg)](docs/media/mir/lens.mp4) |
| Choose **Clusters** and turn on **Vector grid**. Tap a group to inspect nearby objects. Try a catalog of 100,000 points and watch how the visible groups change with scale. | Choose **Map only → Effects off → Lens**. Drag the ring to magnify the second layer 2×. Drag outside it to pan both layers. Try **Divider** for a straight boundary. |

## Mir in the app

On a downloaded map, try these tools in the standard app. To color terrain by altitude, [generate a relief layer](docs/21_ELEVATION_COLOR_LAYERS.md) from downloaded elevation data.

| Try in Bmaps | What to look for |
| --- | --- |
| [Add map objects](docs/15_ANNOTATIONS_AND_GEOJSON.md) | Hold a point to drop a pin. Draw a measured line or polygon, then pan, enable rotation and select objects to check how their hit areas follow the view. |
| [Record an activity](docs/22_TRACK_MODE_AND_TELEMETRY.md#3-map-entry-points-and-layout) | Follow a route or record freely. Review a completed track with a synchronized map, timeline, elevation and speed charts. See [BM-01](docs/KNOWN_ISSUES.md#bm-01) before reusing a recording as a route. |

Maps, annotations and activities stay on the device until you export them.

<details>
<summary>Import and export formats</summary>

| Format | Import | Export |
| --- | --- | --- |
| [`.bmaps`](docs/19_PACKAGE_TRANSFER.md) | New local copy | Map snapshot including map-owned assets |
| MBTiles | [Supported raster and vector subsets](docs/19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset) | Included in map snapshots |
| GeoJSON | [Map objects](docs/15_ANNOTATIONS_AND_GEOJSON.md#geojson-mapping) | Map objects |
| GPX | [Objects and detailed routes](docs/15_ANNOTATIONS_AND_GEOJSON.md#unified-object-import-and-map-owned-routes) | Recorded paths |
| Activity JSON | Export only | [Telemetry, events and activity metadata](docs/22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) |

Detailed routes belong to the map. Recordings and frozen route snapshots belong to the application and survive deletion of the source map. Export activities separately from map packages. Provider secrets stay on the device.

</details>

## Use Mir in your project

Mir is published on [Maven Central](https://repo.maven.apache.org/maven2/io/github/besmax/mir/). You can use it without cloning Bmaps, building C++ or choosing a map provider. Start with **one** dependency.

| Your project | Artifact | What you get |
| --- | --- | --- |
| Compose Multiplatform or Android with Compose | `mir-compose` | Everything in core, Compose drawing, tap handling and mobile tile surfaces |
| Kotlin Multiplatform or plain Kotlin/JVM | `mir-core` | Camera transforms, ordered layers, geometry and hit testing without a UI toolkit |

### 1. Configure Gradle

In the root `settings.gradle.kts`, make sure these repositories are in the dependency block. Keep your existing plugin repositories.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

In an existing Compose Multiplatform module with the Compose compiler plugin (`org.jetbrains.kotlin.plugin.compose`) enabled, add this to `build.gradle.kts` inside the existing `kotlin` block.

```kotlin
sourceSets {
    commonMain.dependencies {
        implementation("io.github.besmax.mir:mir-compose:0.1.0-alpha01")
    }
}
```

For a **Kotlin-only KMP module**, replace `mir-compose` with `mir-core` on that line. For a **single-platform module**, put the chosen dependency in the module's top-level `dependencies` block instead.

<details>
<summary>Android, JVM and version catalog examples</summary>

**Android with Compose** — in the app module's `build.gradle.kts`, with Compose already enabled.

```kotlin
dependencies {
    implementation("io.github.besmax.mir:mir-compose:0.1.0-alpha01")
}
```

**Kotlin/JVM** — for scene math and picking without a native renderer.

```kotlin
dependencies {
    implementation("io.github.besmax.mir:mir-core:0.1.0-alpha01")
}
```

**Version catalog** — merge these entries into the matching sections of `gradle/libs.versions.toml`.

```toml
[versions]
mir = "0.1.0-alpha01"

[libraries]
mir-compose = { module = "io.github.besmax.mir:mir-compose", version.ref = "mir" }
mir-core = { module = "io.github.besmax.mir:mir-core", version.ref = "mir" }
```

Use `implementation(libs.mir.compose)` or `implementation(libs.mir.core)` in place of the corresponding string dependency.

</details>

**Platform setup.** The preview targets Android API 29+ and iOS 16+ on ARM64 devices and Apple Silicon simulators. `mir-compose` brings in `mir-core` and Compose Foundation. Gradle selects the Android native AAR or Apple interop library automatically. No separate `mir-android-native` dependency is needed. Keep Gradle Module Metadata enabled and all Mir artifacts on the same version. The JVM supports the Kotlin plane. Native GPU presentation is mobile-only. See the [tested toolchain and platform limits](mir/DISTRIBUTION.md#release-boundary).

### 2. Draw and select a marker

Create `FirstScene.kt` in `src/commonMain/kotlin` (or `src/main/kotlin` on Android). Kotlin imports start with `bes.max.mir` even though the Maven group is `io.github.besmax.mir`. Sync Gradle and call `FirstScene()` from your existing Compose screen. A blue square appears at the center of a 240 dp canvas. Tap the square to turn it orange, then tap empty space to clear the selection.

<details open>
<summary>FirstScene.kt · complete Compose example</summary>

```kotlin
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import bes.max.mir.Camera
import bes.max.mir.MarkerLayer
import bes.max.mir.SceneImage
import bes.max.mir.SceneMarker
import bes.max.mir.ScenePoint
import bes.max.mir.SceneViewport
import bes.max.mir.compose.MirMap

@Composable
fun FirstScene() {
    var selected by remember { mutableStateOf<String?>(null) }
    val layers = remember(selected) {
        val rgba = if (selected == "gate") {
            byteArrayOf(-1, 90, 0, -1)
        } else {
            byteArrayOf(0, 90, -1, -1)
        }
        val icon = SceneImage(1, 1, rgba)
        val gate = SceneMarker("gate", ScenePoint(0.0, 0.0), icon, 48.0)
        listOf(MarkerLayer("doors", listOf(gate)))
    }
    MirMap(
        viewport = SceneViewport(Camera(0.0, 0.0, 1.0, 0.0), 240, 240),
        layers = layers,
        modifier = Modifier.size(240.dp),
        selectedId = selected,
        onPick = { selected = it }
    )
}
```

</details>

The camera looks at the origin in local units. A single RGBA pixel supplies the marker color. `onPick` returns the frontmost object ID or `null` for empty space. The Compose screen owns selection. This example uses a fixed camera and needs no network access.

### 3. Choose your next step

For a **Kotlin-only** project, follow the [JVM picking example](mir/GUIDE.md#quick-start). For a **mobile map**, start with [MirTileSurface](mir/GUIDE.md#mobile-tile-surface) and supply your own tile reader. The [standalone clients](mir/examples/preview) also show Android and iOS entry points. Their Gradle settings use a local rehearsal repository, so use the Central settings above in your own project.

- **Scene and input** — [ordered layers](mir/GUIDE.md#layers), [gesture anchors](mir/GUIDE.md#gestures), [selection](mir/COOKBOOK.md#compose-selection) and [batched edits](mir/COOKBOOK.md#batched-marker-edits).
- **Streaming** — [raster and vector sources](mir/COOKBOOK.md#stream-a-raster-and-a-styled-vector-layer), [label layout](mir/COOKBOOK.md#place-point-and-road-labels) and [shared work budgets](mir/README.md#shared-tile-capacity).
- **Graphics** — [styled paths](mir/GUIDE.md#styled-paths), [heatmaps and masks](mir/COOKBOOK.md#compose-map-graphics), [perspective](mir/COOKBOOK.md#perspective-surfaces) and [building geometry](mir/COOKBOOK.md#extrude-a-footprint-with-holes).

Review [API stability](mir/GUIDE.md#api-stability) and [redistribution terms](mir/DISTRIBUTION.md#redistributing-binaries) before shipping.

## Build and run

Bmaps targets Android API 30+ and iOS 18.2+. It uses the published Mir release by default. To work on the engine, see [composite builds](docs/9_MAP_ENGINE.md#bmaps-with-maven-artifacts).

Use JDK 21 and Python 3.11 or newer. Install the Android SDK and NDK versions from the [Bmaps catalog](gradle/libs.versions.toml), including SDK CMake 3.22.1 with Ninja. Set `ANDROID_HOME` or configure `sdk.dir`. Only source development needs the Mir checkout and [graphics inputs](docs/9_MAP_ENGINE.md#mir-renderer).

Use Android Studio to run `androidApp`, or build its APK:

```sh
./gradlew :androidApp:assembleDebug
```

On macOS, open `iosApp/iosApp.xcodeproj` in Xcode, choose a simulator or provisioned device, and run the `iosApp` scheme. Its build phase compiles and embeds the shared framework. To verify framework linking directly:

```sh
./gradlew :shared:linkDebugFrameworkIosSimulatorArm64
```

[CI checks](docs/23_CI_CD.md) · [Workflow runs](https://github.com/besmax/Bmaps/actions/workflows/ci.yml) · [Architecture](docs/2_ARCHITECTURE.md) · [Modules](docs/3_MODULES.md) · [Roadmap](docs/ROADMAP.md) · [Known issues](docs/KNOWN_ISSUES.md) · [Contributing](CONTRIBUTING.md)

## An experiment in agent-led development

The project explores how far a developer can take a mobile app by directing coding agents. The maintainer defines the product, sets constraints and evaluates builds. Agents plan and implement changes, write tests and review patches. The [working agreements](AGENTS.md), [Mir implementation plan and decision log](docs/plans/NATIVE_MAP_RENDERER.md) and [recorded results](docs/5_IMPLEMENTATION_PLAN.md#mir-integration-and-stability) document that process.

One example is the [graphics backend experiment](benchmarks/mir/graphics/honor-vulkan-m61.json). We compared a direct Vulkan implementation against bgfx on the same device. The results informed the decision to keep bgfx as the default and pause further work on the direct backend.

## License and attribution

Copyright © 2026 Maksim Bespalov. Canonical project: <https://github.com/besmax/Bmaps>.

Original Bmaps material is available under [PolyForm Noncommercial 1.0.0](LICENSE). When distributing any part of the software, preserve the [required notices](NOTICE) and provide the license text or URL. Include the applicable notices when reusing source fragments. Third-party material retains its [own licenses](THIRD-PARTY-NOTICES.md).

For uses outside the public license's permissions, contact **bespalov.m.9@gmail.com**. Additional permissions and fees are agreed individually in a separate written agreement; see [commercial licensing requests](COMMERCIAL-LICENSE.md). Uses already permitted by the public license require no separate agreement. This is source-available software with noncommercial restrictions.

See [contribution requirements](CONTRIBUTING.md) and [provenance and release-signing guidance](docs/18_LICENSING_AND_PROVENANCE.md). Run `python3 scripts/license_headers.py` to check source notices and packaged license documents.
