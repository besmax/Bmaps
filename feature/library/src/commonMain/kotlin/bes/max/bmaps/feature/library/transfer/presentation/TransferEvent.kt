/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.transfer.presentation

import bes.max.bmaps.core.sharing.SharedDocument
import org.jetbrains.compose.resources.StringResource

sealed interface TransferEvent {
    data class Message(val message: StringResource) : TransferEvent
    data class Share(val document: SharedDocument) : TransferEvent
}
