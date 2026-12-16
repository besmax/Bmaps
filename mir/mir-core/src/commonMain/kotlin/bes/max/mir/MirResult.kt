/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

sealed interface MirResult<out T> {
    data class Ok<T>(val value: T) : MirResult<T>
    data class Err(val reason: MirError) : MirResult<Nothing>
}

enum class MirError {
    WrongThread, Busy, Closed, InvalidArgument, AlreadyAttached, Detached, Missing, StaleSource, SourceFailure, DriverFailure,
}
