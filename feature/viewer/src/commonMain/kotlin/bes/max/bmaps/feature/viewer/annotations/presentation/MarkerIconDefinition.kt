/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import bmaps.feature.viewer.generated.resources.Res
import bmaps.feature.viewer.generated.resources.annotations_place
import org.jetbrains.compose.resources.StringResource

internal enum class MarkerIconDefinition(val id: String, val file: String, val label: StringResource) {
    PLACE("place", "files/markers/place.svg", Res.string.annotations_place),
}
