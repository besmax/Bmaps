/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.domain.mapbuilder.repository.PackageVerificationStage

@Immutable
data class LibraryVerificationProgressUi(
    val stage: PackageVerificationStage = PackageVerificationStage.WAITING,
    val checkedTiles: Long = 0,
    val totalTiles: Long = 0,
)
