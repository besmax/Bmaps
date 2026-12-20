/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package bes.max.mir.tiles

import bes.max.mir.cinterop.mir_tile_plan_v1
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSThread

internal actual fun tilePlan(input: DoubleArray, output: DoubleArray, work: IntArray) =
    input.usePinned { source ->
        output.usePinned { result ->
            work.usePinned { remaining ->
                mir_tile_plan_v1(source.addressOf(0), input.size, result.addressOf(0), output.size, remaining.addressOf(0))
            }
        }
    }

internal actual fun tileThread(): Any = NSThread.currentThread
