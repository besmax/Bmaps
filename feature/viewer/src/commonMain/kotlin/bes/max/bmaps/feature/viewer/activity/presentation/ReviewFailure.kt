/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.activity.presentation

import bes.max.bmaps.domain.activity.model.ActivityFailure
import bes.max.bmaps.domain.activity.model.ActivityResult

internal class ReviewFailure(val reason: ActivityFailure) : Exception()

internal fun <T> ActivityResult<T>.valueOrThrow(): T = when (this) {
    is ActivityResult.Success -> value
    is ActivityResult.Failure -> throw ReviewFailure(reason)
}
