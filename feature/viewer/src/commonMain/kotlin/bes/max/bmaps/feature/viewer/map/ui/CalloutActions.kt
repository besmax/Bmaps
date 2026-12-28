/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.map.ui

import bes.max.bmaps.core.mapengine.GeographicCoordinate
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.feature.viewer.annotations.presentation.CalloutLocationState
import kotlinx.coroutines.flow.StateFlow

internal class CalloutActions(
    val location: StateFlow<CalloutLocationState>,
    val select: (PackageId?, GeographicCoordinate?, Boolean) -> Unit,
    val acceptsPhoto: (PackageId?, String) -> Boolean,
    val edit: (String) -> Unit,
    val move: (String) -> Unit,
    val delete: (String) -> Unit,
)
