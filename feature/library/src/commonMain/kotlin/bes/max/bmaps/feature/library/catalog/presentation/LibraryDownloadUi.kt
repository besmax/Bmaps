/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.mapbuilder.download.BuildJobState
import bmaps.feature.library.generated.resources.*
import org.jetbrains.compose.resources.StringResource

@Immutable
data class LibraryDownloadUi(
    val jobId: String,
    val packageId: String,
    val state: BuildJobState,
    val totalTiles: Long,
    val completedTiles: Long,
    val failureLabel: StringResource?,
    val needsElevationCredentials: Boolean,
) {
    val active: Boolean get() = statusLabel != null
    val statusLabel: StringResource? get() = when (state) {
        BuildJobState.QUEUED -> Res.string.library_queued
        BuildJobState.FINALIZING -> Res.string.library_finalizing
        BuildJobState.RUNNING -> if (missingTiles == 0L) Res.string.library_finishing_assets else Res.string.library_downloading
        BuildJobState.FAILED, BuildJobState.PAUSED, BuildJobState.CANCELLED, BuildJobState.COMPLETED -> null
    }
    val missingTiles: Long get() = (totalTiles - completedTiles).coerceAtLeast(0)
}
