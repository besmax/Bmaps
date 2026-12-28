/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.selection.presentation

import androidx.compose.runtime.Immutable

@Immutable
data class SelectionRectangle(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)
