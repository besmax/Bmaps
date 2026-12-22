/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

/** Four equal square icon cells per immutable texture, each with a one-texel transparent gutter.
 * Supply at most 255 distinct nonempty [keys] and a square [fallback] of 1 through 64 texels.
 * [load] supplies an icon matching that format, or null to use the fallback. Unknown keys
 * share a single fallback slot. Bind this cache to one owner thread and artwork revision.
 * It retains the two most recently used pages. Quads borrowing evicted pages remain valid.
 */
class PoiIconPages(
    keys: List<String>,
    fallback: TextureImage,
    private val load: (String) -> TextureImage?,
) {
    private val keys: List<String>
    private val slots: Map<String, Int>
    private val pages = linkedMapOf<Int, List<PoiIconRegion>>()
    internal var retainedPages = 2
    private val edge = fallback.width
    private val fallbackRgba = fallback.rgba

    init {
        require(edge in 1..64 && fallback.height == edge && fallback.rgba.size == edge * edge * 4)
        require(keys.size <= 255 && keys.all { it.length in 1..128 })
        this.keys = keys.toList()
        slots = keys.mapIndexed { index, key -> key to index + 1 }.toMap()
        require(slots.size == keys.size)
    }

    /** Resolve an icon by catalog key, recycling the least recently used page when needed. */
    fun region(key: String): PoiIconRegion {
        return lookup(key, null)
    }

    internal fun lookup(key: String, frame: MutableMap<Int, List<PoiIconRegion>>?): PoiIconRegion {
        val slot = slots[key] ?: 0
        val index = slot / 4
        frame?.get(index)?.let { return it[slot % 4] }
        val page = pages.remove(index) ?: createPage(index)
        if (pages.size == retainedPages) pages.remove(pages.keys.first())
        pages[index] = page
        frame?.put(index, page)
        return page[slot % 4]
    }

    private fun createPage(index: Int): List<PoiIconRegion> {
        val stride = edge + 2
        val side = stride * 2
        val pixels = ByteArray(side * side * 4)
        for (cell in 0 until 4) {
            val slot = index * 4 + cell
            if (slot > keys.size) break
            val rgba = if (slot == 0) fallbackRgba else load(keys[slot - 1])?.takeIf {
                it.width == edge && it.height == edge && it.rgba.size == edge * edge * 4
            }?.rgba ?: fallbackRgba
            val left = (cell % 2) * stride + 1
            val top = (cell / 2) * stride + 1
            for (row in 0 until edge) {
                val start = row * edge * 4
                rgba.copyInto(pixels, ((top + row) * side + left) * 4, start, start + edge * 4)
            }
        }
        val image = TextureImage(side, side, pixels)
        return List(4) { cell ->
            val left = (cell % 2) * stride + 1
            val top = (cell / 2) * stride + 1
            PoiIconRegion(image, left.toFloat() / side, top.toFloat() / side,
                (left + edge).toFloat() / side, (top + edge).toFloat() / side)
        }
    }
}

/** Normalized UV rectangle for a point-of-interest icon on a shared page. */
class PoiIconRegion internal constructor(
    /** Immutable premultiplied RGBA page shared by neighboring icons. */
    val image: TextureImage,
    /** Left texture edge in normalized page coordinates. */
    val left: Float,
    /** Top texture edge in normalized page coordinates. */
    val top: Float,
    /** Right texture edge in normalized page coordinates. */
    val right: Float,
    /** Bottom texture edge in normalized page coordinates. */
    val bottom: Float,
)
