/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import bes.max.bmaps.domain.mapbuilder.download.BuildProgress
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import bes.max.bmaps.domain.mapbuilder.repository.PackageVerificationProgress
import bmaps.feature.library.generated.resources.*
import kotlinx.collections.immutable.toImmutableList

internal fun stateLabel(state: PackageState) = when (state) {
    PackageState.READY -> Res.string.library_ready
    PackageState.BUILDING -> Res.string.library_downloading
    PackageState.FINALIZING -> Res.string.library_finalizing
    PackageState.PAUSED -> Res.string.library_paused
    PackageState.FAILED -> Res.string.library_failed
    PackageState.DELETING -> Res.string.library_deleting
    PackageState.CORRUPT, PackageState.MISSING -> Res.string.library_damaged
}

internal fun PackageSummary.toLibraryUi() = LibraryMapUi(
    id = id.value,
    header = LibraryMapHeaderUi(name, MapAvatar.entries.firstOrNull { it.storageKey == avatarKey } ?: MapAvatar.MAP),
    state = state,
    sizeBytes = sizeBytes,
    hasElevationData = hasElevationData,
    totalTiles = totalTiles,
    downloadedTiles = downloadedTiles,
    favourite = favourite,
    bounds = bounds?.let { LibraryBoundsUi(it.south, it.west, it.north, it.east) },
    zoomLevels = zoomLevels.sorted().toImmutableList(),
)

internal fun BuildProgress.toLibraryUi() = LibraryDownloadUi(
    jobId = jobId.value,
    packageId = packageId.value,
    state = state,
    totalTiles = totalTiles,
    completedTiles = completedTiles,
    failureLabel = failure?.libraryLabel(),
    needsElevationCredentials = failure == PackageFailure.ElevationCredentialsRequired || failure == PackageFailure.ElevationAccessDenied,
)

internal fun PackageVerificationProgress.toLibraryUi() = LibraryVerificationProgressUi(stage, checkedTiles, totalTiles)

private fun PackageFailure.libraryLabel() = when (this) {
    PackageFailure.NetworkUnavailable -> Res.string.library_network_failed
    PackageFailure.AuthenticationRequired -> Res.string.library_credentials_required
    PackageFailure.ElevationCredentialsRequired -> Res.string.library_elevation_key_required
    PackageFailure.ElevationAccessDenied -> Res.string.library_elevation_access_denied
    PackageFailure.ElevationUnavailable -> Res.string.library_elevation_unavailable
    PackageFailure.ProviderDownloadNotAllowed -> Res.string.library_provider_blocked
    is PackageFailure.SizeLimitExceeded -> Res.string.library_size_limit
    is PackageFailure.InsufficientStorage -> Res.string.library_storage_full
    is PackageFailure.RateLimited -> Res.string.library_rate_limited
    PackageFailure.TileUnavailable -> Res.string.library_tiles_unavailable
    PackageFailure.ActivityInProgress -> Res.string.library_map_in_use
    PackageFailure.Conflict -> Res.string.library_source_changed
    else -> Res.string.library_action_failed
}
