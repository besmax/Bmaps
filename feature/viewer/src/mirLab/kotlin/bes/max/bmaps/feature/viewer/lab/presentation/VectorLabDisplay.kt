/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab.presentation

import androidx.compose.runtime.Immutable
import bes.max.bmaps.core.mapengine.vector.MapVectorFeature
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@Immutable
internal data class VectorLabCategory(val id: String, val visible: Boolean)

internal fun vectorLabCategories(available: Set<String>, hidden: Set<String>): ImmutableList<VectorLabCategory> =
    (available + hidden).sorted().map { VectorLabCategory(it, it !in hidden) }.toImmutableList()

@Immutable
internal data class VectorLabAttribute(val name: String, val value: String)

@Immutable
internal data class VectorLabFeatureDetails(
    val layer: String,
    val id: String?,
    val attributes: ImmutableList<VectorLabAttribute>,
)

internal fun MapVectorFeature.toLabDetails() = VectorLabFeatureDetails(
    layer, id, attributes.entries.sortedBy { it.key }.map { VectorLabAttribute(it.key, it.value) }.toImmutableList(),
)
