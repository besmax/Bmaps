/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class ReviewSeries(
    val id: String,
    val metric: StringResource,
    val source: String,
    val unit: String,
    val points: ImmutableList<ChartPoint>,
    val count: Long,
    val minimum: String,
    val maximum: String,
    val mean: String,
    val measurements: ImmutableList<ChartPoint?> = persistentListOf(),
)
