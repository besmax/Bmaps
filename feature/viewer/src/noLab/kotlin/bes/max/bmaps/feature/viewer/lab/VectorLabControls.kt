/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.lab

import androidx.compose.runtime.Composable
import bes.max.bmaps.core.mapengine.RasterMapRenderer

/** Provides the vector diagnostics slot in the normal profile. */
@Composable
fun VectorLabControls(renderer: RasterMapRenderer) = Unit

@Composable
internal fun VectorPairButton(renderer: RasterMapRenderer) = Unit

@Composable
internal fun VectorPairScreen(renderer: RasterMapRenderer, rotation: Boolean) = Unit
