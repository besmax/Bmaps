# Raster layer composition

## Constructor and alignment

After selecting an area, map settings offer **Add provider layer**. Choose another catalog provider/style, for example OSM as the root and ArcGIS satellite as an additional layer where the existing provider configuration permits downloading. Each additional layer receives a stable UUID. The root retains its `base` ID. The dialog supports removal, ordering of additional layers, and visibility; the viewer can also reorder the root. Download settings do not expose opacity: every downloaded layer starts at full opacity, and independent opacity is adjusted only in the offline viewer.

A two-thumb, integer-stepped range slider selects minimum and maximum zoom, including every intermediate level. A provider with only one level shows that fixed level. Restored sparse drafts are expanded to a continuous range within provider limits; submission rejects gaps. Existing sparse packages remain readable.

Every layer inherits exactly the selected geographic bounds and zoom levels. Presentation validates each provider’s declared coverage, Web Mercator projection, square tile dimensions, supported zoom levels, raster content, and configured download permission before submission. Tile dimensions must match across providers. Changing zoom selection triggers validation again on submission. Credential resolution and current provider capability checks remain in the existing provider/download infrastructure. No reprojection, offsets, tile resizing, or zoom substitution is attempted. Reopening an incompatible package reports an alignment error before renderer configuration.

Estimates include all selected layers, even hidden ones. Up to 32 layers share the same bounds. The [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) is disabled.

## Configuration and rendering

The root remains `map_data.mbtiles`; additional assets remain `layers/<layer-id>.mbtiles`. Each manifest layer carries its source, bounds, exact zoom levels, matrix metadata, attribution, visibility, opacity, and `renderOrder`. Manifest list order stays the root-first download sequence. Render order is independent of filenames; older manifests with absent order use stable list order. This is an additive version 1 field and requires no Room migration.

The offline viewer opens local tile sources for all visible layers with nonzero opacity. All share one validated pyramid. Contiguous levels support automatic zoom when engine dimensions allow it; sparse or oversized pyramids retain explicit downloaded-level selection. Date-line regions remain separate canonical tile windows. The Layers panel exposes both selections and opens through the shared `MapIconButton` with a layers icon.

MapComposeMP 1.1.3 ignores bottom-layer opacity and skips overlays if the bottom tile is absent. The adapter supplies a correctly sized transparent PNG backing tile, generated once per renderer session using the native image encoder. Every package layer becomes an overlay, allowing independent root opacity and visibility. The backing tile has no provider or package file and emits no tile events. All-hidden maps are valid and display the map background.

Layers are listed bottom to top. Visibility, order, and completed opacity gestures preview while the dialog is open. Save atomically replaces `config.json`; Cancel restores the previously committed settings. Source attribution is shown in the controls, and the info dialog includes distinct attribution from all package layers. Rendering uses only local MBTiles; provider links open only on explicit user action.

## Download and recovery

Android builds a sequential unique WorkManager chain: root worker, then one worker per additional layer. iOS runs the same layer-scoped operations in sequence within its existing foreground/background opportunity. Each worker opens only its own incomplete source. A predecessor with missing tiles prevents further layers from starting, and any typed failure leaves the package incomplete and restorable.

Layer completion is determined from committed MBTiles counts. Restore skips finished layers, including their provider access, then downloads only missing tiles in the remaining layer. A boundary between layers persists QUEUED, so interrupted work can resume. Pause/cancel continue to address the whole package. The shared progress counter includes every layer/tile identity, and final promotion requires all layers to be complete.

Ready-manifest updates preserve the root and additional file paths. Room metadata is updated after the atomic file replacement. On restart, reconciliation discards `.part` files and indexes the committed manifest, preserving the previous or new complete configuration after interruption.

## Layer test coverage

- `DownloadRunnerTest`: separate-provider layering, root completion barrier, per-layer worker boundaries, and skipping a completed root on restore.
- `DownloadValidationTest`: per-provider coverage, continuous selected zooms, download policy, and tile dimensions.
- `MapSaveSettingsTest`: inclusive zoom ranges, updated estimates, invalid endpoints, sparse draft normalization, and single-level providers.
- `OfflinePyramidTest`: mismatched bounds, projection, dimensions, and exact zoom selections; compatible sparse selections.
- `ViewerViewModelTest`: preview/save/cancel, restored render order and opacity, and stable root asset identity.
- Android/iOS `PackageStorageScenarios.layerConfigurationSurvivesReopening`: two MBTiles files, settings after database recreation, and interrupted manifest replacement cleanup.

## Generated elevation layer — 2026-10-09

Raster composition now accepts one locally generated elevation layer alongside provider layers. It has the root's exact matrix/levels/dimensions and complete tile coverage, using transparent PNGs for missing DEM regions. Visibility, opacity, render order, preview, Save/Cancel, and attribution follow existing layer controls. Generate/Regenerate opens an independent settings dialog and schedules a durable operation; it is not rolled back by cancelling a presentation draft. Initial opacity is 0.5; regeneration preserves presentation. The generated layer counts toward the 32-layer bound and has its own effective raster size limit. Actual map storage grows accordingly. See `21_ELEVATION_COLOR_LAYERS.md`.

**Elevation palette endpoints.** The generated-layer legend displays the shades selected for minimum and maximum elevations, including crossed/equal positions. Regeneration keeps normal visibility, opacity and ordering and stores the chosen endpoint positions in the generated layer's options. Legacy reversed layers retain their legend/appearance. See `21_ELEVATION_COLOR_LAYERS.md`.
