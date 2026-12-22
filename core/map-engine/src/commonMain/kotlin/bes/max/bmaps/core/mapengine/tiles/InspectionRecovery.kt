/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

// Limit recovery to one attempt per continuous visit, even if visible parents exceed the cache.
internal class InspectionRecovery<K> {
    private val attempted = mutableSetOf<K>()

    fun retain(visible: Set<K>) = attempted.retainAll(visible)
    fun offer(parent: K, queued: MutableSet<K>) = parent !in attempted && queued.add(parent)
    fun start(parent: K) = attempted.add(parent)
    fun cancel(parent: K) = attempted.remove(parent)

    fun keepCached(parent: K, cancelled: Boolean, resident: Boolean, refreshed: Boolean): Boolean {
        if (cancelled) cancel(parent)
        return resident && !refreshed
    }
}
