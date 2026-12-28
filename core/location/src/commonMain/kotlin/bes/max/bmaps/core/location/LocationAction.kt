/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.location

enum class LocationAction {
    RequestPermission,
    OpenSettings,
    UseLocation;

    fun perform(access: LocationAccess, useLocation: () -> Unit) {
        when (this) {
            RequestPermission -> access.requestPermission(openSettingsIfDenied = true)
            OpenSettings -> access.openSettings()
            UseLocation -> useLocation()
        }
    }
}

val LocationStatus.action: LocationAction
    get() = when (this) {
        LocationStatus.PERMISSION_DENIED, LocationStatus.PRECISE_PERMISSION_REQUIRED -> LocationAction.RequestPermission
        LocationStatus.DISABLED -> LocationAction.OpenSettings
        LocationStatus.WAITING, LocationStatus.ACTIVE, LocationStatus.STALE, LocationStatus.UNAVAILABLE,
        LocationStatus.TIMED_OUT, LocationStatus.INVALID_FIX -> LocationAction.UseLocation
    }
