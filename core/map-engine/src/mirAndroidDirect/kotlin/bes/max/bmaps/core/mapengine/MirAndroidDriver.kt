/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine

import android.view.Surface
import androidx.annotation.Keep
import bes.max.mir.sample.RendererImplementation

internal val mirAndroidDriver: RendererImplementation? = RendererImplementation.Direct
internal typealias MirAndroidNative = MirDirectAndroidNative

@Keep
internal object MirDirectAndroidNative {
    init { System.loadLibrary("mir_direct") }

    external fun start(
        surface: Surface, width: Int, height: Int, backend: Int, path: String, token: String, owner: LongArray,
    ): Int
    external fun resize(owner: Long, width: Int, height: Int): Int
    external fun upload(owner: Long, slot: Int, width: Int, height: Int, pixels: ByteArray): Int
    external fun frame(owner: Long, width: Int, height: Int, slots: IntArray, vertices: FloatArray, atlasSlots: Long): Int
    external fun stop(owner: Long): Int
}
