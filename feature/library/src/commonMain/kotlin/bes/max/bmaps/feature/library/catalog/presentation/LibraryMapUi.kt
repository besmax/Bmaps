/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.mapbuilder.model.MapAvatar
import bes.max.bmaps.domain.mapbuilder.model.PackageState
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.StringResource

@Immutable
data class LibraryMapUi(
    val id: String,
    val header: LibraryMapHeaderUi,
    val state: PackageState,
    val sizeBytes: Long,
    val hasElevationData: Boolean,
    val totalTiles: Long,
    val downloadedTiles: Long,
    val favourite: Boolean,
    val bounds: LibraryBoundsUi?,
    val zoomLevels: ImmutableList<Int>,
) {
    val ready: Boolean get() = state == PackageState.READY
    val recoverable: Boolean get() = state == PackageState.FAILED || state == PackageState.PAUSED
    val damaged: Boolean get() = state == PackageState.CORRUPT || state == PackageState.MISSING
    val canVerify: Boolean get() = ready || damaged
    val statusLabel: StringResource get() = stateLabel(state)
    val name: String get() = header.name
    val avatar: MapAvatar get() = header.avatar
    val missingTiles: Long get() = (totalTiles - downloadedTiles).coerceAtLeast(0)
}
