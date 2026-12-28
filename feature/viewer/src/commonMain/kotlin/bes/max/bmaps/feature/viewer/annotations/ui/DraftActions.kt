/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.ui

internal class DraftActions(
    val name: (String) -> Unit,
    val description: (String) -> Unit,
    val color: (String) -> Unit,
    val icon: (String) -> Unit,
    val replaceVertex: (Int) -> Unit,
    val removeVertex: (Int) -> Unit,
    val properties: (Boolean) -> Unit,
    val undo: () -> Unit,
    val save: () -> Unit,
    val requestDiscard: () -> Unit,
)
