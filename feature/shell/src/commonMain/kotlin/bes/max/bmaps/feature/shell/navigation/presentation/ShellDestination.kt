/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.shell.navigation.presentation

import bmaps.feature.shell.generated.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

enum class ShellDestination(val route: String, val label: StringResource, val icon: DrawableResource) {
    LIBRARY("library", Res.string.library, Res.drawable.ic_library),
    CONSTRUCTOR("constructor", Res.string.build, Res.drawable.ic_build),
    VIEWER("viewer", Res.string.viewer, Res.drawable.ic_viewer),
}
