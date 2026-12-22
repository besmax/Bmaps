/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import platform.Foundation.NSProcessInfo
import platform.Foundation.thermalState
import platform.Foundation.lowPowerModeEnabled
import platform.Foundation.NSProcessInfoThermalState.*

@androidx.compose.runtime.Composable
internal actual fun deviceLoadProbe(): () -> DeviceLoad = {
    val info = NSProcessInfo.processInfo
    val state = info.thermalState
    DeviceLoad(hot = state == NSProcessInfoThermalStateSerious || state == NSProcessInfoThermalStateCritical,
        powerSave = info.lowPowerModeEnabled)
}

internal actual fun activeTileProcessors(): Int = platform.Foundation.NSProcessInfo.processInfo.activeProcessorCount.toInt()
