/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.overlay

internal class MarkerHeap<T : Comparable<T>>(private val capacity: Int) {
    val entries = ArrayList<T>()
    fun canAdmit(rank: T) = entries.size < capacity || rank > entries[0]

    fun offer(entry: T) {
        if (entries.size < capacity) {
            var index = entries.size
            entries.add(entry)
            while (index > 0) {
                val parent = (index - 1) / 2
                if (entries[parent] <= entry) break
                entries[index] = entries[parent]
                index = parent
            }
            entries[index] = entry
            return
        }
        if (entry <= entries[0]) return
        var index = 0
        while (2 * index + 1 < entries.size) {
            var child = 2 * index + 1
            if (child + 1 < entries.size && entries[child + 1] < entries[child]) child++
            if (entry <= entries[child]) break
            entries[index] = entries[child]
            index = child
        }
        entries[index] = entry
    }
}
