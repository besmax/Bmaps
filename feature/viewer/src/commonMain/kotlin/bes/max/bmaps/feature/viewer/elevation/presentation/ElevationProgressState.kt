/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.elevation.presentation

import bes.max.bmaps.domain.mapbuilder.elevation.relief.ElevationGenerationJob
import org.jetbrains.compose.resources.StringResource

data class ElevationProgressState(val job: ElevationGenerationJob? = null, val error: StringResource? = null)
