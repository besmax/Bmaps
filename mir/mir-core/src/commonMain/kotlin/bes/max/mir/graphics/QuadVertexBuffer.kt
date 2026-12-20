/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

/** Reusable, single-threaded storage for synchronous graphics submissions. */
class QuadVertexBuffer {
    private val unit = floatArrayOf(0f,0f,1f,0f,1f,1f,0f,1f)
    private var data = FloatArray(0)

    /**
     * Packs the staged [frame] during [TextureSlotCache.render]'s submit callback.
     * Each draw contributes eight coordinates followed by opacity, in slot-array order.
     * If any draw uses a texture region, each record also ends with eight UV floats.
     * Consume or copy the returned array before the next call, which may overwrite it.
     */
    fun pack(frame: GraphicsFrame): FloatArray {
        val stride = if (frame.draws.any { it.uv != null }) 17 else 9
        val size = frame.draws.size * stride
        if (data.size != size) data = FloatArray(size)
        var offset = 0
        for (index in frame.draws.indices) {
            val draw = frame.draws[index]
            draw.xy.copyInto(data, destinationOffset = offset)
            data[offset + 8] = draw.opacity
            if (stride == 17) (draw.uv ?: unit).copyInto(data, destinationOffset = offset + 9)
            offset += stride
        }
        return data
    }
}
