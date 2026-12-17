/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.recovery

import bes.max.mir.recovery.RendererBackend.Gles
import bes.max.mir.recovery.RendererBackend.Metal
import bes.max.mir.recovery.RendererBackend.Vulkan
import bes.max.mir.recovery.RendererPlatform.Android29
import bes.max.mir.recovery.RendererPlatform.Android30Plus
import bes.max.mir.recovery.RendererPlatform.Ios
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RendererRecoveryTest {
    private class Disk : RendererStore {
        var value: String? = null
        var writable = true
        val summaries = mutableListOf<String>()

        override fun read() = value

        override fun write(state: String): Boolean {
            if (writable) value = state
            return writable
        }

        override fun publishAttempt(token: String) {
            check(value != null)
            summaries.add(token)
        }
    }

    private val disk = Disk()

    private fun launch(
        number: Int,
        platform: RendererPlatform = Android30Plus,
        fatal: String? = null,
        exits: List<RendererExit> = emptyList(),
        store: Disk = disk,
    ) = RendererRecovery(
        store,
        platform,
        RendererLaunch("launch-$number", 81, "mir:sample", number * 1000L),
        fatal,
        exits,
    )

    private fun native(token: String) = RendererExit(81, "mir:sample", 1500L, token, true)

    private fun RendererDecision.attempt(expected: RendererBackend): RendererAttempt =
        assertIs<RendererAttempt>(this).also { assertEquals(expected, it.backend) }

    @Test
    fun consumesJournalWrittenBeforeThePolicyMovedToCore() {
        disk.value = "M26v1\nfalse\nfalse\nfalse\nlaunch-1\n81\nmir:sample\n1000\nVulkan\n1\ntrue"
        val owner = launch(2, fatal = "mir26:launch-1:1:Vulkan")
        assertTrue(owner.storageReady)
        assertEquals(RendererCrash(Vulkan, true, RendererEvidence.Fatal), owner.crash)
        assertEquals("M26v1\nfalse\ntrue\nfalse", disk.value)
        val next = owner.begin().attempt(Gles)
        assertEquals("mir26:launch-2:1:Gles", next.token)
        assertTrue(owner.cancel(next))
        assertNull(launch(3, fatal = next.token).crash)
    }

    @Test
    fun startupIsDurableBeforeReturningAndAbandonmentDoesNotCount() {
        val first = launch(1)
        val attempt = first.begin().attempt(Vulkan)
        assertEquals(listOf(attempt.token), disk.summaries)
        assertTrue(attempt.token.encodeToByteArray().size in 1..128)
        assertEquals(RendererStop.Busy, first.begin())
        val next = launch(2)
        assertEquals(0, next.crashCount)
        assertNull(next.crash)
        assertNotEquals(attempt.token, next.begin().attempt(Vulkan).token)
        assertNull(launch(3, fatal = attempt.token, exits = listOf(native(attempt.token))).crash)
    }

    @Test
    fun nativeCrashDuringInitAndDelayedAbortAfterPresentationAreDistinguished() {
        for (healthy in listOf(false, true)) {
            val store = Disk()
            val first = launch(1, store = store)
            val attempt = first.begin().attempt(Vulkan)
            if (healthy) {
                val work = RendererSurface(first).attach()
                assertTrue(work.presented())
                assertTrue(work.presented())
            }
            val next = launch(2, exits = listOf(native(attempt.token)), store = store)
            assertEquals(RendererCrash(Vulkan, healthy, RendererEvidence.NativeExit), next.crash)
            assertEquals(1, next.crashCount)
            next.begin().attempt(Gles)
        }
    }

    @Test
    fun pidReuseWrongProcessClockSkewMissingSummaryOtherReasonsAndAmbiguityDoNotCount() {
        val token = launch(1).begin().attempt(Vulkan).token
        val record = native(token)
        val previous = disk.value
        for (history in listOf(
            emptyList(),
            listOf(record.copy(pid = 82)),
            listOf(record.copy(processName = "mir")),
            listOf(record.copy(timestampMillis = 999)),
            listOf(record.copy(timestampMillis = 2000)),
            listOf(record.copy(token = null)),
            listOf(record.copy(token = "other")),
            listOf(record.copy(nativeCrash = false)),
            listOf(record, record.copy(nativeCrash = false)),
            listOf(record, record.copy(timestampMillis = 1550)),
        )) {
            disk.value = previous
            val next = launch(2, exits = history)
            assertNull(next.crash, history.toString())
            assertEquals(0, next.crashCount)
            next.begin().attempt(Vulkan)
        }
        disk.value = previous
        val mixed = listOf(record.copy(token = "old", timestampMillis = 200), record)
        assertEquals(1, launch(2, exits = mixed).crashCount)
    }

    @Test
    fun explicitFatalWinsOnceEvenWithAnExitAndNoNewGraphicsLaunch() {
        val token = launch(1).begin().attempt(Vulkan).token
        val history = listOf(native(token))
        val next = launch(2, fatal = token, exits = history)
        assertEquals(RendererCrash(Vulkan, false, RendererEvidence.Fatal), next.crash)
        assertEquals(1, next.crashCount)
        val again = launch(3, fatal = token, exits = history)
        assertNull(again.crash)
        assertEquals(1, again.crashCount)
        assertEquals(RendererStop.Safe, again.begin(Vulkan))
        again.begin().attempt(Gles)
    }

    @Test
    fun twoCrashingBackendsStaySafeEvenWhenForcedOrManuallyToggled() {
        val first = launch(1).begin().attempt(Vulkan)
        val second = launch(2, fatal = first.token).begin().attempt(Gles)
        val third = launch(3, fatal = second.token)
        assertEquals(2, third.crashCount)
        assertEquals(RendererStop.Safe, third.begin())
        assertTrue(third.setManualSafe(true))
        assertTrue(third.setManualSafe(false))
        val fourth = launch(4)
        assertEquals(RendererStop.Safe, fourth.begin(Gles))
        assertEquals(RendererStop.Safe, fourth.begin(Vulkan))
        assertEquals(2, disk.summaries.size)
    }

    @Test
    fun legacyAndIosRequireExplicitEvidenceAndKeepManualSelectionAcrossRestarts() {
        for ((platform, backend) in listOf(Android29 to Vulkan, Ios to Metal)) {
            val store = Disk()
            val first = launch(1, platform, store = store)
            val attempt = first.begin().attempt(backend)
            assertTrue(first.setManualSafe(true))
            assertSame(attempt, first.active)
            val next = launch(2, platform, exits = listOf(native(attempt.token)), store = store)
            assertEquals(0, next.crashCount)
            assertTrue(next.manualSafe)
            assertEquals(RendererStop.Safe, next.begin(backend))
            assertTrue(next.setManualSafe(false))
            val third = launch(3, platform, store = store)
            val current = third.begin().attempt(backend)
            assertTrue(RendererSurface(third).attach().presented())
            val fourth = launch(4, platform, current.token, store = store)
            assertEquals(RendererCrash(backend, true, RendererEvidence.Fatal), fourth.crash)
            if (platform == Ios) assertEquals(RendererStop.Safe, fourth.begin())
            else fourth.begin().attempt(Gles)
            assertTrue(store.summaries.isEmpty())
        }
    }

    @Test
    fun cleanCancellationRetiresInitAndPresentedIdentity() {
        for (healthy in listOf(false, true)) {
            val first = launch(1)
            val attempt = first.begin().attempt(Vulkan)
            val work = RendererSurface(first).attach()
            if (healthy) assertTrue(work.presented())
            assertTrue(first.cancel(attempt))
            assertNull(first.active)
            assertFalse(work.isCurrent())
            assertFalse(first.cancel(attempt))
            val next = launch(2, fatal = attempt.token, exits = listOf(native(attempt.token)))
            assertEquals(0, next.crashCount)
        }
    }

    @Test
    fun reattachmentRejectsPendingWorkWithoutRetiringOtherSurfacesOrTheDevice() {
        val owner = launch(1)
        val attempt = owner.begin().attempt(Vulkan)
        val left = RendererSurface(owner)
        val right = RendererSurface(owner).attach()
        val pending = left.attach()
        left.detach()
        assertFalse(pending.isCurrent())
        val current = left.attach()
        assertFalse(pending.presented())
        assertTrue(right.isCurrent())
        assertTrue(current.isCurrent())
        assertFalse(current === left.attach())
        assertFalse(current.isCurrent())
        assertSame(attempt, owner.active)
        assertTrue(right.presented())
        assertEquals(RendererStop.Stale, owner.recover(attempt))
        assertSame(attempt, owner.active)
    }

    @Test
    fun fallbackRearmsBeforeRetryAndRetiresAllPendingWorkThenStops() {
        val owner = launch(1)
        val first = owner.begin().attempt(Vulkan)
        val pending = List(2) { RendererSurface(owner).attach() }
        val fallback = owner.recover(first).attempt(Gles)
        assertNotEquals(first.token, fallback.token)
        assertEquals(listOf(first.token, fallback.token), disk.summaries)
        assertTrue(pending.none { it.isCurrent() || it.presented() })
        assertFalse(owner.cancel(first))
        assertEquals(RendererStop.Stale, owner.recover(first))
        assertSame(fallback, owner.active)
        assertEquals(RendererStop.Exhausted, owner.recover(fallback))
        assertNull(owner.active)
        assertEquals(RendererStop.Exhausted, owner.begin())
        assertEquals(0, launch(2, fatal = fallback.token).crashCount)
    }

    @Test
    fun cancellationDoesNotRestoreFailedVulkanOrReuseAttemptTokens() {
        val owner = launch(1)
        val first = owner.begin().attempt(Vulkan)
        val fallback = owner.recover(first).attempt(Gles)
        assertTrue(owner.cancel(fallback))
        val next = owner.begin().attempt(Gles)
        assertNotEquals(fallback.token, next.token)
        assertNull(launch(2, fatal = fallback.token, exits = listOf(native(first.token))).crash)
    }

    @Test
    fun debugOverridesAndMetalDoNotSilentlySwitchOnFailure() {
        for (backend in listOf(Vulkan, Gles, Metal)) {
            val platform = if (backend == Metal) Ios else Android30Plus
            val owner = launch(1, platform, store = Disk())
            val unsupported = if (backend == Metal) Vulkan else Metal
            assertEquals(RendererStop.Unsupported, owner.begin(unsupported))
            val forced = owner.begin(backend).attempt(backend)
            assertEquals(RendererStop.Exhausted, owner.recover(forced))
            assertEquals(RendererStop.Exhausted, owner.begin())
        }
    }

    @Test
    fun corruptStateOrFailedMarkerWritesNeverPermitRiskyStartup() {
        disk.value = "broken"
        assertEquals(RendererStop.StorageFailure, launch(1).begin())
        disk.value = null
        val owner = launch(1)
        disk.writable = false
        assertFalse(owner.setManualSafe(true))
        assertFalse(owner.manualSafe)
        assertEquals(RendererStop.StorageFailure, owner.begin())
        assertNull(owner.active)
        assertTrue(disk.summaries.isEmpty())
    }

    @Test
    fun failedConsumptionKeepsFatalReplayableAndFailedRetryInvalidatesPendingWork() {
        val first = launch(1)
        val attempt = first.begin().attempt(Vulkan)
        val pending = RendererSurface(first).attach()
        disk.writable = false
        assertEquals(RendererStop.StorageFailure, first.recover(attempt))
        assertFalse(pending.isCurrent())
        assertEquals(RendererStop.StorageFailure, launch(2, fatal = attempt.token).begin())
        disk.writable = true
        val next = launch(3, fatal = attempt.token)
        assertEquals(1, next.crashCount)
        next.begin().attempt(Gles)
    }

    @Test
    fun processSelectionRejectsChangesEvenAfterCleanStop() {
        val owner = launch(1)
        val first = owner.begin(Gles).attempt(Gles)
        assertEquals(RendererImplementation.Bgfx, first.implementation)
        assertEquals(RendererStop.RestartRequired, owner.begin(Vulkan))
        assertEquals(RendererStop.RestartRequired, owner.begin(implementation = RendererImplementation.Direct))
        assertSame(first, owner.active)
        assertTrue(owner.cancel(first))
        assertEquals(RendererStop.RestartRequired, owner.begin(Vulkan))
        assertEquals(1, disk.summaries.size)
        val resumed = owner.begin().attempt(Gles)
        assertTrue(owner.cancel(resumed))
        launch(2).begin(Vulkan).attempt(Vulkan)
    }

    @Test
    fun absentDriverCannotArmOrLockTheProcess() {
        val owner = launch(1)
        assertEquals(RendererStop.Unsupported, owner.begin(implementation = RendererImplementation.Direct))
        assertTrue(disk.summaries.isEmpty())
        owner.begin().attempt(Vulkan)
    }

    @Test
    fun directDeviceLossInvalidatesAllSurfacesBeforeOneBoundedRetryThenFallback() {
        val owner = RendererRecovery(disk, Android30Plus, RendererLaunch("direct", 81, "mir", 1000),
            null, emptyList(), directAvailable = true)
        val first = owner.begin(implementation = RendererImplementation.Direct).attempt(Vulkan)
        val surfaces = List(2) { RendererSurface(owner) }
        val pending = surfaces.map { it.attach() }
        assertTrue(pending.first().presented())
        val retry = owner.reconstruct(first).attempt(Vulkan)
        assertEquals(RendererImplementation.Direct, retry.implementation)
        assertNotEquals(first.token, retry.token)
        assertTrue(pending.none { it.isCurrent() })
        assertEquals(RendererStop.Stale, owner.reconstruct(first))
        val next = surfaces.map { it.attach() }
        val fallback = owner.reconstruct(retry).attempt(Gles)
        assertTrue(next.none { it.isCurrent() })
        assertEquals(RendererImplementation.Direct, fallback.implementation)
        assertEquals(RendererStop.RestartRequired, owner.begin(Vulkan))
        assertEquals(RendererStop.RestartRequired, owner.begin(implementation = RendererImplementation.Bgfx))
        assertEquals(RendererStop.Exhausted, owner.reconstruct(fallback))
    }

    @Test
    fun explicitVulkanNeverFallsBackAfterReattachment() {
        val owner = launch(1)
        assertTrue(owner.cancel(owner.begin(Vulkan).attempt(Vulkan)))
        val next = owner.begin().attempt(Vulkan)
        assertEquals(RendererStop.Unsupported, owner.reconstruct(next))
        assertEquals(RendererStop.Exhausted, owner.recover(next))
    }

    @Test
    fun restartCannotClearPersistedVulkanFailure() {
        val token = launch(1).begin().attempt(Vulkan).token
        val owner = launch(2, fatal = token)
        val gles = owner.begin().attempt(Gles)
        assertTrue(owner.cancel(gles))
        assertEquals(RendererStop.Safe, owner.begin(Vulkan))
        assertNull(owner.active)
    }

    @Test
    fun automaticVulkanCannotBecomeForcedOnTheNextSurface() {
        val owner = launch(1)
        assertTrue(owner.cancel(owner.begin().attempt(Vulkan)))
        assertEquals(RendererStop.RestartRequired, owner.begin(Vulkan))
        assertNull(owner.active)
        val current = owner.begin().attempt(Vulkan)
        owner.recover(current).attempt(Gles)
    }
}
