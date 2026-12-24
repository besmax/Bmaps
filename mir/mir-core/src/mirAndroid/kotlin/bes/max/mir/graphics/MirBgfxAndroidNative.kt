/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import android.view.Surface

/** Low-level Android raster binding. Requires [bes.max.mir.mirNativeAvailable]. Call on the surface owner thread. Zero indicates success. */
object MirBgfxAndroidNative {
    init {
        if (!bes.max.mir.mirNativeAvailable()) throw UnsatisfiedLinkError("Incompatible Mir native library")
    }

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
    /** Submit pane-local quads to equal texture and indexed views along the longer axis of the full surface. */
    external fun pairedFrame(owner: Long, width: Int, height: Int, slots: IntArray, vertices: FloatArray, atlasSlots: Long): Int
    /**
     * Submits [slots] and [vertices] to [owner] at [width] by [height] pixels.
     * [atlasSlots] identifies quadrant textures. Pass [groups] from [ComposedFrame.packedGroups].
     * Set [paired] for two pane-local views.
     */
    external fun composedFrame(
        owner: Long, width: Int, height: Int, slots: IntArray, vertices: FloatArray,
        atlasSlots: Long, groups: IntArray, paired: Boolean,
    ): Int
    /** Attach optional packed vector geometry after a successful texture upload. */
    external fun indexedUpload(owner: Long, slot: Int, bytes: ByteArray): Int
    /** Compare the texture on the left with indexed geometry on the right. */
    external fun indexedSplit(owner: Long, enabled: Boolean): Int
    /** Write indexed draws, raster draws, resident bytes and uploaded bytes into four slots. */
    external fun indexedStats(owner: Long, output: LongArray): Int
    /** Release the surface and its device resources for this owner. */
    external fun stop(owner: Long): Int
}
