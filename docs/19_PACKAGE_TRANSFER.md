# Package transfer and native documents

## Ownership and entry points

`PackageTransfer` in `domain:map-builder` accepts caller-owned `RawSource`/`RawSink` streams, independently of pickers, share sheets, or future network transports. `LocalPackageRepository` implements it under the existing package-operation mutex. `core:storage` owns bounded copying, SHA-256, SQLite snapshots, and private workspaces; all filesystem and stream IO uses kotlinx-io. Catalog-pinned Okio supplies only the incremental hash primitive. `core:sharing` owns native launchers and temporary outbound files. `:shared` contributes bindings only.

The library offers **Import map file** and **Share map** for ready packages. A separate `PackageTransferViewModel` owns busy/cancel state and Channel-backed share/error events. A transfer stays busy until its job finishes cleanup. Each picked document is released once, including rejection or cancellation before dispatch. Sharing first creates a private `.bmaps` file, then presents the platform share sheet. Import always creates a new copy; it never replaces an existing package. Names, original creation/modification timestamps, source identities, attribution, layer order/opacity/visibility, annotations, elevation identity, and auxiliary assets are preserved. Device-local favourites/avatar preferences and credentials are not exported.

**Map objects → Import GeoJSON or GPX file** and pasted input require an opened map and explicit confirmation through MapObjectsViewModel. GPX routes retain full grouped geometry/heights/times in the package route asset; waypoints and GeoJSON become package annotations. Route and annotation commits have explicit partial-result/retry state. [Document 15](15_ANNOTATIONS_AND_GEOJSON.md#unified-object-import-and-map-owned-routes) owns input limits, mapping and confirmation behavior. AnnotationFileViewModel owns outbound package annotation GeoJSON. Recorded-path GPX and activity JSON exports use the separate contract linked below.

## Version 1 `.bmaps` wire format

This is an uncompressed framed stream, not ZIP. PNG/JPEG tiles and compressed DEMs are already encoded; an explicit frame avoids decompression expansion and platform-specific ZIP behavior.

| Field | Encoding |
| --- | --- |
| Magic | Seven ASCII bytes `BMAPS\r\n` |
| Transfer version | Signed 32-bit big-endian integer, exactly `1` |
| Manifest length | Signed 32-bit big-endian integer, 1–1,048,576 |
| Manifest | Exactly that many UTF-8 bytes, using package manifest schema 1 |
| Manifest digest | 64 lowercase ASCII hex characters, SHA-256 of those exact manifest bytes |
| Payload | Assets concatenated in manifest order: layer tile databases, annotations if present, elevation if present, then auxiliary assets |
| End | EOF immediately after the last asset; trailing bytes are rejected |

Every asset carries its exact snapshot `sizeBytes` and mandatory SHA-256 in the transfer manifest. Each payload consumes exactly its declared length. The manifest is the only path/size table; there are no additional entry names to disagree with it. Checksums detect corruption, not sender authenticity.

Both directions cap transfers at 1,024 assets and 32,000,000,000 payload bytes, with a 1 MiB header. These are transfer resource limits, not a new aggregate limit on locally built packages. Raster layers use the same [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) as locally built maps. Imports preflight space for payloads plus database rewriting, then check free space during copies. Snapshot creation and outbound copying also require free space; failures discard unfinished files. Whole assets and whole archives are never buffered in memory. Copy/hash chunks are at most 65,536 bytes; tile validation is bounded by the existing 2 MB tile maximum.

## Snapshot and integrity protocol

Export holds the repository operation lock across manifest recovery, validation, snapshot creation, hashing, and streaming. Annotation commits and layer-presentation updates use the same lock. Raster assets and `annotations.db` are copied with SQLite `VACUUM INTO`, which includes committed WAL data in a consistent standalone database. Immutable elevation/auxiliary assets are streamed as bytes. Snapshot sizes and hashes replace manifest asset metadata only in the exported snapshot; the live package is unchanged. Private snapshot directories are removed on success, failure, and cancellation, and cleared during repository startup reconciliation.

Import validates version, manifest structure, paths, limits, and declared raster sizes before extracting into `staging/import-<UUID>`. Paths use the existing safe-component/no-symlink boundary, with at most eight components. Absolute paths, traversal, case-folded duplicate paths, reserved manifest names, journal/sidecar names, missing bytes, checksum mismatches, and unexpected trailing data are rejected. Asset files cannot be links because the format has only raw byte payloads.

After checksum verification, imports validate tile format/dimensions, SQLite integrity, unique tile identities, exact selected-level coverage, annotation ownership, annotation geometry and stored bounds, and elevation file structure. Package-owned SQLite triggers/views are rejected. Each layer and the annotation database are rebound to the new package ID. Since rebinding changes database bytes, local manifests record new sizes and clear the verified transfer digests; future exports compute new digests. Final verification precedes atomic directory promotion and catalog insertion. All layers must have completeness evidence; unknown manifest/transfer versions are rejected without migration.

The commit boundary is deliberately non-cancellable: cancellation before it deletes staging; once promotion begins, a verified package may finish committing. Process death before promotion leaves no ready package. Unregistered `import-*` staging directories are deleted on reconciliation. A fully verified directory promoted before catalog insertion is reindexed through the existing orphan-package verification path. There is no resumable import job or background transfer service; interrupted work is discarded and the user can retry.

## Standalone MBTiles subset

The library accepts `.mbtiles` with standard `metadata` and `tiles` columns (including readable normalized-schema views), declared WGS-84 `bounds`, PNG, JPEG or supported MVT content, TMS rows, Web Mercator tiles, 256- or 512-pixel square images for raster sources, and actual zoom levels 0–30. A declared `scheme`, `crs`, or `srs` must agree with those conventions. Actual selected levels are discovered from the database; noncontiguous levels are preserved. Every selected level must completely cover the declared rectangle/date-line regions. Duplicate tile identities, gaps, invalid images, and inconsistent dimensions are rejected.

Vector inputs use `format=pbf` or `format=mvt`, raw MVT 2.x or one gzip member per nonempty tile. The logical side is 512 pixels. The encoded and uncompressed limits are each 1 MiB. Import checks every tile with [frozen v1 geometry passes](../core/map-engine/src/commonMain/kotlin/bes/max/bmaps/core/mapengine/vector/VectorPackageV1.kt) independent of display colors and requires at least one visible feature or named point per layer. Empty geometry in individual nonempty messages is valid. The same check applies to provider-free vector layers in a transferred `.bmaps`. For [downloaded OpenFreeMap areas](12_DOWNLOAD_PIPELINE.md#openfreemap-offline-areas), transfer preserves attribution and source identity, validates each payload with the dense path decoder and retains the 2 MiB per-tile bound. No style URL, sprite server or network font is needed. The stored payload remains byte-identical across normalization and export.

Import streams the input to a bounded private file, then rewrites tiles into Bmaps' canonical MBTiles schema, preserving attribution and assigning a new package identity. The temporary source is removed before package verification. Both source and normalized layer are bounded by the raster layer limit. WebP, arbitrary projections, XYZ-row databases, sparse tile sets, missing bounds, and legacy directories without a transfer header are not supported by this initial flow. This explicit subset retains the current package completeness invariant; broader standalone MBTiles support requires a separate format/coverage decision.

## Native access and cleanup

Android uses the Storage Access Framework document picker and opens the returned content URI while importing. It does not request broad storage permission or persist access grants. Outbound files use a non-exported `FileProvider` restricted to `cache/bmaps-share/`, with read-only URI grants and `ClipData`. Recipients never receive raw filesystem paths.

On iOS, `UIDocumentPickerViewController` requests a copy, including materialization of provider-backed files. The source balances any acquired security-scoped access around its open stream and disposes the picker-created copy afterward. `UIActivityViewController` shares the private file and supplies a popover anchor for iPad.

Outbound files are retained so receivers can finish reading after the share sheet returns. `SharedDocumentStore` serializes creation, removes partial outputs on failure/cancellation, and cleans abandoned `.part` files plus completed files older than 24 hours when first used in a process. Completed share files are private cache data and may also be purged by the OS. The repository's snapshot workspace is separate from this recipient-facing cache.

## Transfer test coverage

- `TransferStreamsTest`: known SHA-256 vector/chunking, header corruption, future transfer versions, truncation, exact payload boundaries, cancellation propagation.
- `ManifestContractsTest.transferPathsAndDigestAreValidatedBeforeExtraction`: traversal, absolute/reserved/case-colliding paths, invalid digests, and excessive declared size.
- `SqliteSnapshotTest` on Android/iOS: snapshot includes a committed row still in WAL while excluding a later write.
- `PackageStorageScenarios.transferRoundTripAndInterruptedImport`, exposed on both native targets: two layers, rendering settings, freshly committed annotations, elevation bytes/identity, auxiliary bytes, import-as-copy collisions, truncated/tampered/trailing streams, cancellation cleanup, interrupted staging/snapshot cleanup, reopen, and standalone PNG MBTiles normalization. Its minimal TIFF checks byte preservation only; it does not establish real DEM sampling correctness.

Implementation references: [SQLite snapshot semantics](https://www.sqlite.org/lang_vacuum.html), [Android file URI grants](https://developer.android.com/training/secure-file-sharing/share-file), and [Apple document picker](https://developer.apple.com/documentation/uikit/uidocumentpickerviewcontroller).

## Generated elevation layer transfer — 2026-10-09

A generated elevation layer is a normal manifest raster asset, included in SQLite snapshots, byte-size/hash accounting, export payloads, import validation, and package identity rebinding. Its optional palette/range metadata and visibility/opacity/order survive transfer. Only the currently referenced version is exported; private generation job/provisional files are excluded. Imported maps include the generated layer in their actual stored size. See `21_ELEVATION_COLOR_LAYERS.md`.

**Persisted annotation heights.** Complete-package transfer preserves vertex heights inside the copied `annotations.db` features. GeoJSON object export/import preserves the optional `bmaps-elevations` property, including null entries and vertical-reference metadata, with vertex/height reordering together for polygon winding. The existing native transfer scenario includes a saved negative EGM2008 height. See `15_ANNOTATIONS_AND_GEOJSON.md`.

## Activity exports

Recorded-path GPX and activity telemetry JSON are standalone exports, separate from `.bmaps` package transfer. [Document 22, section 8.11](22_TRACK_MODE_AND_TELEMETRY.md#811-activity-browsing-review-and-sharing) owns payload fields, disclosed omissions, output/revision limits and cancellation; this document owns native temporary-file/access/sharing lifetime. Independent activity stores and snapshots never join package inventory.

## Map-owned route transfer

Detailed GPX/recorded routes occupy the package's registered `routes.json` auxiliary asset and are included in the existing `.bmaps` format as immutable bytes with export size/digest. Archive import validates the version-1 route document and geometry, then rebinds route IDs from the source map to the new imported map; segments, controls, coordinates, heights and source times stay intact. The rewritten asset's size replaces archive metadata and verified archive hashes are cleared under the existing rebinding rule. Map deletion removes user routes; recorded activities/frozen snapshots remain independent. All native/pasted object imports require an open map. Unassigned routes are repository-only records. The authoritative route identity and consistency rules are in [document 22](22_TRACK_MODE_AND_TELEMETRY.md#812-map-owned-route-storage). No transfer/manifest/database version increase is introduced.
