/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.recovery

internal data class RendererMarker(
    val launch: RendererLaunch,
    val backend: RendererBackend,
    val sequence: Long,
    val presented: Boolean = false,
) {
    val token = "mir26:${launch.id}:$sequence:${backend.name}"

    fun attribute(
        platform: RendererPlatform,
        restartedAt: Long,
        fatalToken: String?,
        exits: List<RendererExit>,
    ): RendererCrash? {
        if (fatalToken == token) return RendererCrash(backend, presented, RendererEvidence.Fatal)
        if (platform != RendererPlatform.Android30Plus) return null

        // PID reuse and missing or ambiguous summaries cannot establish launch identity.
        val exit = exits.singleOrNull {
            it.pid == launch.pid && it.processName == launch.processName &&
                it.timestampMillis in launch.startedAtMillis until restartedAt
        }
        if (exit?.token != token || !exit.nativeCrash) return null
        return RendererCrash(backend, presented, RendererEvidence.NativeExit)
    }
}

internal data class RendererRecoveryState(
    val manualSafe: Boolean = false,
    val vulkanFailed: Boolean = false,
    val safe: Boolean = false,
    val marker: RendererMarker? = null,
) {
    fun consume(crash: RendererCrash?): RendererRecoveryState = when (crash?.backend) {
        RendererBackend.Vulkan -> copy(marker = null, vulkanFailed = true)
        RendererBackend.Gles, RendererBackend.Metal -> copy(marker = null, safe = true)
        null -> copy(marker = null)
    }

    fun encode(): String {
        val fields = mutableListOf("M26v1", manualSafe.toString(), vulkanFailed.toString(), safe.toString())
        marker?.let {
            fields.addAll(
                listOf(
                    it.launch.id, it.launch.pid.toString(), it.launch.processName,
                    it.launch.startedAtMillis.toString(), it.backend.name, it.sequence.toString(), it.presented.toString(),
                ),
            )
        }
        return fields.joinToString("\n")
    }

    companion object {
        fun decode(value: String): RendererRecoveryState? {
            if (value.length > 1024) return null
            val fields = value.split('\n')
            if (fields[0] != "M26v1" || fields.size !in listOf(4, 11)) return null
            return RendererRecoveryState(
                fields[1].toBooleanStrictOrNull() ?: return null,
                fields[2].toBooleanStrictOrNull() ?: return null,
                fields[3].toBooleanStrictOrNull() ?: return null,
                if (fields.size == 4) null else decodeMarker(fields) ?: return null,
            )
        }

        private fun decodeMarker(fields: List<String>): RendererMarker? {
            val launch = RendererLaunch(
                fields[4], fields[5].toIntOrNull() ?: return null,
                fields[6], fields[7].toLongOrNull() ?: return null,
            )
            if (!launch.valid()) return null
            return RendererMarker(
                launch,
                RendererBackend.entries.find { it.name == fields[8] } ?: return null,
                fields[9].toLongOrNull()?.takeIf { it > 0 } ?: return null,
                fields[10].toBooleanStrictOrNull() ?: return null,
            )
        }
    }
}

internal fun RendererLaunch.valid(): Boolean =
    id.length in 1..64 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' } &&
        pid > 0 && startedAtMillis > 0 && processName.length in 1..255 && '\n' !in processName && '\r' !in processName
