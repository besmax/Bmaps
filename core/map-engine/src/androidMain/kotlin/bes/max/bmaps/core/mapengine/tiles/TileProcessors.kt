/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import android.app.ActivityManager
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun deviceLoadProbe(): () -> DeviceLoad {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val power = context.getSystemService(PowerManager::class.java)
        val activity = context.getSystemService(ActivityManager::class.java)
        val sample = {
            val memory = ActivityManager.MemoryInfo()
            val low = runCatching { activity?.getMemoryInfo(memory); memory.lowMemory }.getOrDefault(false)
            DeviceLoad(
                hot = android.os.Build.VERSION.SDK_INT >= 29 && runCatching { (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE }.getOrDefault(false),
                powerSave = runCatching { power?.isPowerSaveMode == true }.getOrDefault(false),
                lowMemory = low,
            )
        }
        sample
    }
}

internal actual fun activeTileProcessors(): Int = Runtime.getRuntime().availableProcessors()
