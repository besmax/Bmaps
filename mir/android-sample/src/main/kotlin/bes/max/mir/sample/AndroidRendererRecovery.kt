/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import bes.max.mir.recovery.RendererExit
import bes.max.mir.recovery.RendererLaunch
import bes.max.mir.recovery.RendererPlatform
import bes.max.mir.recovery.RendererRecovery
import bes.max.mir.recovery.RendererStore
import java.io.File
import java.io.IOException
import java.util.UUID

/** Open once in the process coordinator, before any activity starts graphics. */
internal fun openAndroidRendererRecovery(context: Context, fatalToken: String?): RendererRecovery {
    val launch = RendererLaunch(
        UUID.randomUUID().toString(),
        Process.myPid(),
        Application.getProcessName(),
        System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()),
    )
    val modern = Build.VERSION.SDK_INT >= 30
    val manager = if (modern) {
        try {
            context.getSystemService(ActivityManager::class.java)
        } catch (_: RuntimeException) {
            null
        }
    } else null
    return RendererRecovery(
        AndroidRendererStore(context.noBackupFilesDir, manager),
        if (modern) RendererPlatform.Android30Plus else RendererPlatform.Android29,
        launch,
        fatalToken,
        manager?.history(context.packageName).orEmpty(),
    )
}

private fun ActivityManager.history(packageName: String): List<RendererExit> {
    if (Build.VERSION.SDK_INT < 30) return emptyList()
    return try {
        getHistoricalProcessExitReasons(packageName, 0, 32).map { exit ->
            RendererExit(
                exit.pid,
                exit.processName,
                exit.timestamp,
                exit.processStateSummary?.decodeToString(),
                exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE,
            )
        }
    } catch (_: RuntimeException) {
        emptyList()
    }
}

private class AndroidRendererStore(directory: File, private val manager: ActivityManager?) : RendererStore {
    private val file = File(directory, "mir-renderer-state")
    private val pending = File(directory, "mir-renderer-state.new")

    override fun read(): String? = try {
        when {
            !file.exists() -> null
            file.length() !in 1..4096L -> ""
            else -> file.readText()
        }
    } catch (_: IOException) {
        ""
    } catch (_: SecurityException) {
        ""
    }

    override fun write(state: String): Boolean = try {
        pending.outputStream().use {
            it.write(state.encodeToByteArray())
            it.fd.sync()
        }
        pending.renameTo(file)
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    override fun publishAttempt(token: String) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            manager?.setProcessStateSummary(token.encodeToByteArray())
        } catch (_: RuntimeException) {
            // The OS may throttle summaries. Only a matching fatal breadcrumb remains reliable.
        }
    }
}
