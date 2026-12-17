/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal const val mirRequested = false

@Composable
internal fun MirGraphicsSurface(
    session: Long?, frame: MirGraphicsFrame?, capture: MapPresentationCapture?, modifier: Modifier, unavailable: () -> Unit,
): Unit =
    error("Mir graphics are disabled in this build")

internal fun decodeMirPixels(bytes: ByteArray): MirPixels? = null
