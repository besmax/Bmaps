/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.constructor.map.presentation

import androidx.compose.runtime.Immutable
import org.jetbrains.compose.resources.StringResource

@Immutable
internal data class MapSourceUi(
    val providerId: String,
    val styleId: String,
    val providerName: String,
    val styleName: String,
    val policyUrl: String,
    val credentialKey: String?,
    val requiresAccount: Boolean,
    val supportsAreaSelection: Boolean,
    val unavailableReason: StringResource?,
)
