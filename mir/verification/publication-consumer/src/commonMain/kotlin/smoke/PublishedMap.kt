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
import bes.max.mir.compose.MirView
import bes.max.mir.tiles.MirRenderer
import bes.max.mir.tiles.MirTileSource
import bes.max.mir.tiles.TileFrame
import bes.max.mir.tiles.TileSubmission

/** Compiles the map entry point against the external JVM and iOS variants. */
@Composable
fun PublishedMap(viewport: SceneViewport) {
    MirMap(viewport) {}
}

/** Compile streaming layers without direct dependencies on Mir internals or Bmaps. */
@Composable
fun PublishedStream(
    renderer: MirRenderer,
    viewport: SceneViewport,
    generation: Long,
    raster: MirTileSource,
    vector: MirTileSource,
    present: (TileFrame) -> TileSubmission,
) {
    MirView(renderer, viewport, generation, present) {
        tileLayer("scan", raster)
        tileLayer("paths", vector, opacity = .5f)
    }
}
