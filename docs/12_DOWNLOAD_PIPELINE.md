# Download pipeline and current state

## User flow

After choosing an area, the settings dialog accepts a map name and an inclusive zoom range and shows tile count, advisory decimal MB, available storage, and an optional elevation dataset. The local-time default name is `yyyy-MM-dd_HH:mm`. New maps default to zoom levels 13–15, with both endpoints clamped to the source’s supported range. Reopening retained settings preserves their selection; a retained selection with no supported levels falls back to the source minimum. Presentation validates the name, provider coverage, projection, and zoom limits independently before submission. Estimates use the same coverage calculation as execution. The dialog immediately shows a preliminary average-cost estimate, then refines it asynchronously from spatial tile samples for raster sources. Submission uses the latest displayed estimate and requires free space of at least twice the combined estimate (all layers plus elevation) for working files. Storage checks physical capacity with the per-layer ceiling disabled. Estimates are advisory, not measured final download sizes.

Notification permission is requested at submission where needed. Denial does not prevent downloading or library progress. Successful submission returns to the library. Active downloads appear above the map list with durable completed/total counters and pause/cancel controls. Incomplete entries show warnings, missing tile counts, actionable failure guidance, and Restore. Cancel in this UI retains partial work. List loading uses the database's keyset pagination and can continue beyond 200 maps.

Tile-only manifests explicitly contain `elevation: null`. Optional OpenTopography GeoTIFF downloading, secure key entry/replacement, and required-asset completion are implemented in `16_ELEVATION_DOWNLOADS.md`.

## OpenFreeMap offline areas

Choose **Build a map → OpenFreeMap · Vector → Open map → Choose area**. Trace a rectangle, tap **Accept**, choose source levels and tap **Download map**. The download stores original PBF payloads in MBTiles. It uses the existing job, pause, recovery and library flow. The source operates as the base layer with optional elevation. Separate raster provider layers use the raster constructor. The size estimate uses a fixed average and never prefetches vector tiles.

The [public service terms](https://openfreemap.org/tos/) allow up to 3,000 tiles and 50 MB per user-started download, up to four parallel requests and require an identifying User-Agent. The constructor and executor check the tile count. Storage checks cumulative accepted payload bytes including earlier attempts before writing. File size also includes SQLite metadata and other assets. A larger area requires separate user-selected downloads. The provider limits do not apply to local imports.

The viewer obtains [vector contours and detail levels](9_MAP_ENGINE.md#online-vector-detail) from the local database. No catalog, credentials or network fallback are needed. Compare the same area, source zoom and quality mode on both paths to separate rendering from network latency.

## Execution and recovery

`TileDownloadPlanner` streams tile keys rather than allocating a full plan. `DurableDownloadExecutor` owns start/pause/cancel/resume commands, persists the request before scheduling, and uses stable package IDs for idempotent submission. `DownloadRunner` has four concurrent tile operations globally, bounded per-job queues, and reuses the provider adapter's request pacing, concurrency limits, and bounded retry/backoff behavior. Native schedulers receive only durable job identity, not credentials.

Production downloads check raster headers/dimensions before committing. Full pixel decoding remains the renderer's responsibility. Successful logical tile identities are authoritative in MBTiles; Room carries durable job state and progress. A missing response records a failed tile and continues; an exhausted typed network/provider failure checkpoints the failure and stops the job. Unattempted tiles remain implicitly missing. Restore enumerates the stored coverage and skips committed tiles, downloading only what is missing. Required missing tiles prevent finalization.

Fresh execution checks the configured provider download capability and source configuration. Restore rechecks these before fetching more tiles. A complete staged tile set skips tile sources; a requested DEM must also be committed before finalization. The runner can finalize a complete set of assets locally. Native scheduling can still require connectivity for Restore. See [BM-03](KNOWN_ISSUES.md#bm-03). Provider capability configuration is an application gate, not evidence of external download entitlement; the existing local provider configuration changes are preserved.

Manual pause, failure, and retained cancellation survive restart. Interrupted queued/running/finalizing work reconciles to queued work; a promoted complete package is reindexed instead. Cancellation joins runner cleanup and closes sources. Finalization uses the Phase 4 durable promotion protocol and is retryable across the promotion/metadata boundary. No package schema version change is introduced by Phase 5.

## Android

`AndroidDownloadScheduler` uses unique WorkManager work per package with a connected-network constraint. The injected worker factory is configured through the application entry point. It accepts both the current `download.MapDownloadWorker` / `elevation.relief.ElevationGenerationWorker` class names and their former names directly under `bes.max.bmaps.domain.mapbuilder`, so WorkManager entries scheduled before package reorganization can still execute. `MapDownloadWorker` supplies foreground `dataSync` information, a low-importance notification channel, throttled progress updates, an application content intent, and a Pause action. The manifest declares the foreground service and notification permissions and disables automatic WorkManager initialization in favor of the injected configuration.

On API 31+, system interruption requeues retained work while explicit cancellation pauses it. Older Android versions conservatively pause when the stop reason cannot be distinguished; Restore remains available. Foreground work is still subject to platform restrictions and quotas. See [Android long-running workers](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/long-running).

## iOS

`IosDownloadScheduler` registers `bes.max.bmaps.downloads` during application launch, before launch completion, on the main queue. The application declares background processing and the permitted task identifier. Foreground downloads use a UIKit background lifetime extension; BGProcessingTask supplies later OS-scheduled processing opportunities with a network requirement. Both execute the existing Ktor Darwin transport and shared runner.

Expiration cancels and joins active work, preserves checkpoints, and requests another opportunity. If scheduling is unavailable, retained work is paused for manual restore. Foreground activation resumes queued jobs. Background completion/failure uses localized local notifications when permitted; the library supplies live progress. There is no continuous Android-style progress notification.

This implementation does not use background URLSession transfers and does not promise ongoing transfer while suspended, immediate background execution, or continuation after user force quit. Background timing belongs to iOS. See [Apple BGProcessingTask network requirements](https://developer.apple.com/documentation/backgroundtasks/bgprocessingtaskrequest/requiresnetworkconnectivity).

## Phase 7 layer execution

The constructor can add provider/style layers to the selected area. Every layer uses the same selected zoom levels, with presentation validation against each provider’s coverage and tile matrix. Combined estimates include all layers, including hidden layers. `estimatedLargestLayerBytes` remains available in the estimate contract; `estimatedPackageBytes` drives combined size display and free-space checks. The root writes to `map_data.mbtiles`; each additional layer writes to `layers/<layer-id>.mbtiles`. Initial visibility and opacity are persisted in the durable request and manifest.

Android schedules a unique sequential WorkManager chain with one worker per layer, carrying the package job identity and durable layer index. Additional workers execute only after successful predecessor completion. iOS executes the same layer-scoped runner sequentially within its foreground/background processing opportunity. A runner checks that predecessors are complete before opening the next source. Missing root tiles stop the chain. Each layer closes its source and persists QUEUED at the boundary; only completion of the entire package triggers finalization and READY. Restore skips completed layers without reopening their providers and skips committed tiles within incomplete layers. No Room schema change is needed: layer requests and manifests are already serialized durably.

## Local elevation generation scheduling — 2026-10-09

Elevation color generation is a separate local job, not an extra network download stage or a change to the package's READY status. It uses the shared generator, Android `ElevationGenerationWorker` in the existing worker factory, and a distinct iOS BGProcessingTask identifier with no network requirement. Private durable options/progress and provisional MBTiles support interrupted execution. Native application startup initializes the new scheduler alongside download scheduling. The original download's tile totals remain unchanged; actual package byte totals grow when the generated asset commits. See `21_ELEVATION_COLOR_LAYERS.md` for behavior and lifecycle limits.

## Background size estimates

The [raster layer size policy](6_CONTRACTS_AND_PACKAGE_FORMAT.md#raster-layer-size-policy) applies to every layer. The [transfer format](19_PACKAGE_TRANSFER.md#version-1-bmaps-wire-format) has independent resource limits.

The settings ViewModel owns a cancellable, dialog-scoped background estimate and an `estimating` flag. A 350 ms debounce avoids sampling every slider movement. The spinner and localized “Calculating size…” text appear alongside the estimate; settings and confirmation remain available. Changing levels/layers/elevation cancels the old calculation, and confirmation snapshots the current estimate for submission. Invalid composition/download capability prevents sampling. Size uncertainty no longer rejects an area against 300 MB; unavailable/overflowed estimates and insufficient free space still prevent submission.

`SampledDownloadEstimator` samples up to nine distinct spatial positions per zoom/coverage rectangle (up to eighteen across the dateline), without enumerating the tile matrix. Each layer prioritizes zooms with the largest tile counts. Requests share the existing provider transport, credentials, pacing and validation; estimator concurrency is two, each read has a three-second deadline, and the total refinement deadline is twenty seconds. Measured means replace the 32,000-byte fallback only for successful sampled zooms. Missing/failed tiles do not count as zero-size successes. Results update progressively and source sessions close on success, timeout, or cancellation. Unmeasured zooms retain the fallback. Sampling incurs a small amount of network traffic; it does not persist sampled tile payloads into download staging.

Refined layer size is 65,536 bytes of database reserve plus the sum of tile counts multiplied by `ceil(mean payload bytes * 1.08) + 128`. This is an approximate SQLite-overhead model, not a guaranteed upper bound; spatial content variability and actual database page packing need device calibration. DEM retains its existing dataset/coverage estimate. An application-scoped bounded cache keeps up to 2,048 measured tile lengths keyed by source/style, effective configuration, endpoint parameters, and tile coordinate; it holds no credentials or image payloads and does not survive restart.
