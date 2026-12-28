/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.location

import kotlin.test.*

class LocationActionTest {
    @Test
    fun eachStatusDispatchesExactlyOneAction() {
        for (status in LocationStatus.entries) {
            val calls = mutableListOf<String>()
            val access = object : LocationAccess {
                override fun requestPermission(openSettingsIfDenied: Boolean) {
                    assertTrue(openSettingsIfDenied)
                    calls += "request"
                }

                override fun openSettings() {
                    calls += "settings"
                }
            }
            status.action.perform(access) { calls += "map" }
            val expected = when (status) {
                LocationStatus.PERMISSION_DENIED, LocationStatus.PRECISE_PERMISSION_REQUIRED -> "request"
                LocationStatus.DISABLED -> "settings"
                else -> "map"
            }
            assertEquals(listOf(expected), calls, status.name)
        }
    }
}
