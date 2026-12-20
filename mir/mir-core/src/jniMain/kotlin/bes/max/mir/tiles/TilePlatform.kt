/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.tiles

import bes.max.mir.MirJni

internal actual fun tilePlan(input: DoubleArray, output: DoubleArray, work: IntArray) =
    MirJni.tilePlan(input, output, work)

internal actual fun tileThread(): Any = Thread.currentThread()

internal actual fun tileCapacity(state: IntArray, limit: Int, demand: Int, event: Int, flags: Int) =
    MirJni.tileCapacity(state, limit, demand, event, flags)
