/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import android.view.Surface

/** Low-level Android raster binding. Call on the surface owner thread. Zero indicates success. */
object MirDirectAndroidNative {
    init { System.loadLibrary("mir_direct") }

    /** Attach a surface in pixels. On success owner[0] receives the handle used until stop. */
    external fun start(
        surface: Surface, width: Int, height: Int, backend: Int, path: String, token: String, owner: LongArray,
    ): Int
    /** Update the drawable dimensions in physical pixels. */
    external fun resize(owner: Long, width: Int, height: Int): Int
    /** Upload one RGBA8 texture synchronously. The caller retains the byte array. */
    external fun upload(owner: Long, slot: Int, width: Int, height: Int, pixels: ByteArray): Int
    /** Submit ordered slots and packed quad vertices for one physical viewport. */
    external fun frame(owner: Long, width: Int, height: Int, slots: IntArray, vertices: FloatArray, atlasSlots: Long): Int
    /** Direct uses the fallback texture and reports unsupported. */
    fun indexedUpload(owner: Long, slot: Int, bytes: ByteArray): Int = -1
    /** Direct uses the fallback texture and reports unsupported. */
    fun indexedSplit(owner: Long, enabled: Boolean): Int = -1
    /** Direct uses the fallback texture and reports unsupported. */
    fun indexedStats(owner: Long, output: LongArray): Int = -1
    /** Release the surface and its device resources for this owner. */
    external fun stop(owner: Long): Int
}
