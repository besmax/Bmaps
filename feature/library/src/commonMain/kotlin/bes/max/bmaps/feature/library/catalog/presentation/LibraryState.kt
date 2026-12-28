/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.*
import org.jetbrains.compose.resources.StringResource

@Immutable
data class LibraryState(
    val maps: ImmutableList<LibraryMapUi> = persistentListOf(),
    val progress: ImmutableList<LibraryDownloadUi> = persistentListOf(),
    val loading: Boolean = true,
    val catalogError: StringResource? = null,
    val progressError: StringResource? = null,
    val busy: PersistentSet<String> = persistentSetOf(),
    val savingFavourites: PersistentSet<String> = persistentSetOf(),
    val pages: Int = 1,
    val hasMore: Boolean = false,
    val search: String = "",
    val filter: LibraryFilter = LibraryFilter.ALL,
    internal val selectedDetails: LibraryMapUi? = null,
    val deleteConfirmation: String? = null,
    val actionsExpanded: Boolean = false,
) {
    val error: StringResource? get() = catalogError ?: progressError
    val details: LibraryMapUi? get() = selectedDetails?.let { selected ->
        maps.firstOrNull { it.id == selected.id } ?: selected
    }
    val activeDownloads: ImmutableList<LibraryDownloadUi>
        get() = progress.filter { it.active }.toImmutableList()
}
