/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

import bes.max.mir.cinterop.MIR_ABI_VERSION
import bes.max.mir.cinterop.mir_abi_version
import bes.max.mir.cinterop.mir_session
import bes.max.mir.cinterop.mir_session_create
import bes.max.mir.cinterop.mir_session_destroy
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@OptIn(ExperimentalForeignApi::class)
class MirNativeLinkageTest {
    @Test
    fun linksTheCAbiThroughKotlinNative() = memScoped {
        assertEquals(MIR_ABI_VERSION, mir_abi_version())
        val session = alloc<CPointerVar<mir_session>>()
        session.value = null
        assertEquals(0, mir_session_create(MIR_ABI_VERSION, session.ptr))
        assertNotNull(session.value)
        assertEquals(0, mir_session_destroy(session.ptr))
        assertNull(session.value)
    }
}
