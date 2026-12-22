/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.render

import bes.max.bmaps.core.mapengine.graphics.FrameSubmission
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame

import bes.max.bmaps.core.mapengine.graphics.FrameEffect
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.vector.VectorInspectionState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal expect fun MirGraphicsSurface(
    session: Long?, frame: MirGraphicsFrame?, capture: MapPresentationCapture?, modifier: Modifier, frames: FrameSubmission, inspection: VectorInspectionState, preview: FrameEffect?, unavailable: () -> Unit,
)

internal expect val supportsVectorPair: Boolean
expect val supportsMapTilt: Boolean
