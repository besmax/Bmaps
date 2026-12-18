/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package smoke

import androidx.compose.runtime.Composable
import bes.max.mir.SceneViewport
import bes.max.mir.compose.MirMap

/** Compiles the map entry point against the external JVM and iOS variants. */
@Composable
fun PublishedMap(viewport: SceneViewport) {
    MirMap(viewport) {}
}
