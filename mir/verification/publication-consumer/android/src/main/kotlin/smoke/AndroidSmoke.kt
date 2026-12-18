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
import bes.max.mir.createMirSession
import bes.max.mir.graphics.MirBgfxAndroidNative

/** Opens a session through the transitive core dependency. */
fun openMir() = createMirSession()

/** Compiles against the Android renderer packaged with the release AAR. */
fun resize(owner: Long) = MirBgfxAndroidNative.resize(owner, 320, 240)

/** Verifies the published Android map composable. */
@Composable
fun PublishedMap(viewport: SceneViewport) {
    MirMap(viewport) {}
}
