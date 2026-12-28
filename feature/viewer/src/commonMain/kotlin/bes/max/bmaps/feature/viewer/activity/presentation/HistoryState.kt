/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.runtime.Immutable
import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.history_error
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class HistoryState(
    val search: String = "",
    val busy: Boolean = false,
    val loadingVisible: Boolean = false,
    private val loaded: ImmutableList<HistoryItem>? = null,
    val activeItem: HistoryItem? = null,
    val next: Cursor? = null,
    val failure: Failure? = null,
) {
    val activities: ImmutableList<HistoryItem> get() = loaded ?: persistentListOf()
    val error: StringResource? get() = failure?.let { Res.string.history_error }
    val more: Boolean get() = next != null
    val showEmpty: Boolean get() = loaded?.isEmpty() == true && !busy && error == null

    enum class Failure { Refresh, Append }

    @Immutable
    data class Cursor(val time: Long, val id: String)
}
