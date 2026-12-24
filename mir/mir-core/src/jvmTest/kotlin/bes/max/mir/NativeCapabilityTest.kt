/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import bes.max.mir.tiles.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class NativeCapabilityTest {
    @Test
    fun streamRequiresMatchingNativeLibrary() = runTest {
        val available = mirNativeAvailable()
        val limits = TileLimits(1, 1, 2, 1000, 16, 8, 4096, 4096, 4096, 4096, 4096)
        val result = openMirRenderer(backgroundScope, limits)
        if (available) {
            assertIs<MirResult.Ok<MirRenderer>>(result).value.close()
        } else {
            assertEquals(MirResult.Err(MirError.DriverFailure), result)
            assertFailsWith<IllegalStateException> { MirClusterIndex() }
            assertNull(decodeVectorFeatures(byteArrayOf(1), listOf("room")))
        }
    }
}
