---
type: "vision_and_product"
project: "Bmaps"
purpose: "Define the core product features, storage architecture, and future-proofing requirements for AI agents and developers."
---

# Bmaps: Vision and Product Definition

## 1. Product Overview
Bmaps is an offline-first, privacy-focused map constructor and viewer. It allows users to browse online maps, select specific regions, and compile them into localized offline map packages. The application targets both standard users and professionals requiring advanced geospatial tools, multi-layer rendering, and robust offline capabilities.

## 2. Core Features (MVP)
* **Tile Provider Selection:** Users can select from multiple raster tile providers (e.g., OSM, Satellite). The system must be designed to easily register new providers.
    * A provider has stable identity and one or more separately identified styles. Initial definitions: OSM (WorldStreetMap and OsmAndHd), ArcGIS (World Imagery satellite), Yandex (Map), Thunderforest (Atlas) and OpenFreeMap (Vector).
    * Raster content supports PNG and JPEG. Provider/style configuration includes geographic boundaries, initial scale/scroll, scale limits, source level limits, tile matrix details, and endpoint parameters. Credentials are runtime inputs, not package contents.
* **Offline Constructor:** Users define a bounding box and zoom levels to download map segments for offline use.
    * There is no application-wide zoom cap of 18. Rendering must accommodate all available source/package levels, including level 0, with display scaling separate from source availability. Provider-specific limits still apply to tile requests.
    * The optional 300 MB ceiling per raster layer is disabled. The [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) preserves compatibility with stored settings. Writers check available disk space and require every requested tile before marking a map ready.
* **Layer Composition:** Support for overlaying multiple raster map files on top of each other (initially restricted to identical geographic bounding boxes without offsets).
* **Opacity Control:** Independent transparency/opacity sliders for each rendered tile layer.
* **Annotations & Overlays:** Users can place markers (pins), draw routes, and highlight areas (polygons) on top of the map.
* **Elevation Data (DEM):** Integration of Digital Elevation Models to extract and display altitude information, parsing data from `.tiff` or `.geotiff` files.
    * Phase 9's libtiff feasibility reader supports a bounded, single-band, north-up WGS 84 subset. The offline viewer now shows a black crosshair with white outline, center coordinates in the saved format, and optional altitude rounded to tenths of a meter. Known OpenTopography datasets supply the meter/vertical-reference contract; unknown or unsupported metadata is not interpreted as altitude. Supported encodings, rejected variants, pixel semantics and memory limits are specified in `17_ELEVATION_READER.md`.

## 3. Storage Architecture
Maps are stored entirely locally to maintain offline capabilities. Each downloaded map is packaged into an isolated folder within the device's internal storage.
**Folder Structure Standard:**
* `/{package_id}/` (stable storage identity, independent of the display name)
  * `map_data.mbtiles`: The core SQLite database containing the base tiles.
  * `layers/{layer_id}.mbtiles`: Additional raster layers with identical geographic bounds, listed in rendering order in the versioned manifest.
  * `annotations.db`: A localized SQLite database storing user markers, routes, and polygons. The schema is specifically designed to map directly to GeoJSON geometries and properties. This ensures high-performance spatial queries (viewport bounding box filtering) while allowing frictionless serialization to standard `.geojson` files during package export.
  * `routes.json`: Optional registered auxiliary asset for full imported/recording-derived user routes; travels with the map and is removed on map deletion.
  * `config.json`: Master configuration file defining map boundaries, zoom levels, layers, and metadata.
  * `elevation.geotiff` (or `.tiff`): The DEM matrix for altitude parsing.
  * `*.*`: Any additional required auxiliary files.

Activity recordings, telemetry and frozen route snapshots remain application-owned and readable after source-map deletion. An active activity protects its source map from deletion. Detailed ownership and feature status belong to [document 22](22_TRACK_MODE_AND_TELEMETRY.md#2-product-entities-and-ownership).

The [package format](6_CONTRACTS_AND_PACKAGE_FORMAT.md) defines the manifest and lifecycle. [Storage](11_PACKAGE_STORAGE.md) covers writes and recovery.

## 4. Architectural Future-Proofing
The architecture must remain highly modular to accommodate the following future expansions without requiring fundamental rewrites:
* **Vector tiles.** The offline viewer supports a [bounded MBTiles subset](19_PACKAGE_TRANSFER.md#standalone-mbtiles-subset). The online constructor offers [OpenFreeMap](8_PROVIDER_NETWORKING_AND_CREDENTIALS.md#online-constructor-and-provider-availability) alongside the raster providers. The constructor can [save an OpenFreeMap area](12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas) for offline viewing.
* **Map rendering.** Mir draws online and offline maps, editing overlays, navigation and activity review in standard Android and iOS builds. `core:map-engine` exposes coordinates, camera controls and layer contracts to Bmaps features. Compose provides controls, interactive cards and accessible marker content. [Mir Lab](9_MAP_ENGINE.md#mir-lab-offline-comparison) is an optional diagnostic screen.
* **Professional Grids:** Future UI/UX will include geospatial grid overlays for professional navigation.

## 5. Coordinate Systems
The application handles complex geospatial mathematics and must not be hardcoded to a single projection. The architecture must natively support transformations between multiple coordinate systems, explicitly including:
* **WGS 84 — EPSG:4326** (geographic 2D).
* **SK-42 / Pulkovo 1942 — EPSG:4284** (geographic 2D).
* **PZ-90.11 — EPSG:9475** (geographic 2D).
* Interface contracts for adding new local coordinate reference systems (CRS) as needed.

EPSG:4284 does not select a Gauss–Krüger projected zone; zoned easting/northing systems require separate definitions and are outside this increment. Coordinate system and angular display format remain separate preferences. Package geometry and DEM lookup remain WGS 84; switching the display CRS does not reproject raster tiles or change the DEM vertical reference.

PROJ is the transformation engine behind the renderer-independent contract. Its matching `proj.db` is embedded for offline use; grid-dependent operations are rejected because no grids are bundled. Select operations by area of use, report operation identity and accuracy, reject ballpark fallback, and report unavailable operations explicitly. See `9_MAP_ENGINE.md`.

## 6. Import, Export, and Sharing
The application acts as a hub for geospatial data and must support seamless peer-to-peer package transfers.
* **Standard OS Sharing:** Integration with native intents (Quick Share on Android, AirDrop on iOS).
* **Direct Hardware Transport:** The architecture should anticipate custom data transport protocols for direct device-to-device synchronization in fully offline environments, including Bluetooth Low Energy (GATT) payload chunking and local Wi-Fi (UDP/TCP) file transfers.

## Current location

Online and offline maps show the device location while visible, with an accuracy circle and a My location action. The builder centers once on a fresh location at source zoom 13, constrained by provider and renderer limits; early user interaction preserves the chosen view. Offline maps retain their package viewport and recenter only within package coverage. See [location behavior](20_CURRENT_LOCATION.md). During a [phone activity](22_TRACK_MODE_AND_TELEMETRY.md#810-map-preparation-and-tracking-ui), the recorder supports background updates and the tracking screen supports follow and free camera modes.
