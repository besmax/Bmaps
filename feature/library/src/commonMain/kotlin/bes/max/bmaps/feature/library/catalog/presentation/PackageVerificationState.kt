/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.compose.runtime.Immutable
import org.jetbrains.compose.resources.StringResource

@Immutable
data class PackageVerificationState(
    val summary: LibraryMapUi? = null,
    val running: Boolean = false,
    val cancelling: Boolean = false,
    val progress: LibraryVerificationProgressUi = LibraryVerificationProgressUi(),
    val result: StringResource? = null,
)
