/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import bes.max.mir.SurfaceToken

/** Call on the UI thread, using one token per surface lifetime. Dimensions are physical pixels. */
interface SampleSurface {
    /** Report a new surface or update the dimensions of its existing token. */
    fun available(token: SurfaceToken, width: Int, height: Int)

    /** Return the projection for this attachment, including synchronous size changes. */
    fun currentFrame(token: SurfaceToken): ProbeFrame?

    /** Pause rendering and input for this token until the surface is available again. */
    fun unavailable(token: SurfaceToken)
}
