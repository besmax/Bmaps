/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.presentation

import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.PackageManifest
import bes.max.bmaps.domain.mapbuilder.model.PackageSummary
import org.jetbrains.compose.resources.StringResource

data class ViewerState(
    val summary: PackageSummary? = null,
    val manifest: PackageManifest? = null,
    val loading: Boolean = true,
    val error: StringResource? = null,
    val tileWarning: StringResource? = null,
    val selectedLevel: Int? = null,
    val levels: List<Int> = emptyList(),
    val automaticAvailable: Boolean = false,
    val region: Int = 0,
    val regionCount: Int = 1,
    val immersive: Boolean = false,
    val details: Boolean = false,
    val layersVisible: Boolean = false,
    val reliefDialogVisible: Boolean = false,
    val layerDraft: List<PackageLayer> = emptyList(),
    val attributionVisible: Boolean = false,
    val busy: Boolean = false,
    val annotationPyramid: TilePyramid? = null,
    val vectorOnly: Boolean = false,
)
