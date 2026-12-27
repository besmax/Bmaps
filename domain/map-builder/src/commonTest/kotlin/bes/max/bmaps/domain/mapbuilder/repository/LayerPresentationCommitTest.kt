/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.mapbuilder.repository

import bes.max.bmaps.core.database.DownloadJobRecord
import bes.max.bmaps.core.database.PackageDao
import bes.max.bmaps.core.database.PackagePreferencesRecord
import bes.max.bmaps.core.database.PackageRecord
import bes.max.bmaps.core.mapengine.BoundingBox
import bes.max.bmaps.core.mapengine.ZoomRange
import bes.max.bmaps.domain.mapbuilder.model.LayerId
import bes.max.bmaps.domain.mapbuilder.model.PackageAsset
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageLayer
import bes.max.bmaps.domain.mapbuilder.model.PackageManifest
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest

class LayerPresentationCommitTest {
    private val bounds = BoundingBox(0.0, 0.0, 2.0, 2.0)
    private val zoom = ZoomRange(0, 0)
    private val layer = PackageLayer(LayerId("base"), "Base", null, PackageAsset("map_data.mbtiles", 256), bounds, zoom)
    private val manifest = PackageManifest(1, PackageId("map"), "Map", bounds, zoom, 0, 0, listOf(layer))
    private val updated = manifest.copy(updatedAtEpochMillis = 5, layers = listOf(layer.copy(opacity = 0.5)))
    private val original = PackageRecord(
        "map", "Map", "READY", PackageManifestCodec.encode(manifest), 1024, 0, needsVerification = false
    )

    @Test
    fun cancellationAfterReplacingManifestStillCheckpointsPackageAndJob() = runTest {
        val records = Records(original)
        var file = original.manifestJson
        val save = launch {
            records.commitLayerPresentation(original, updated) { encoded ->
                assertTrue(records.stored.needsVerification)
                file = encoded
                1030L
            }
            fail("Cancellation must reach the caller after commit")
        }
        records.jobRequested.await()
        save.cancel()
        records.resumeJobRead.complete(Unit)
        save.join()

        assertTrue(save.isCancelled)
        assertEquals(updated, PackageManifestCodec.decode(file))
        assertEquals(original.copy(manifestJson = file, sizeBytes = 1030, updatedAtEpochMillis = 5), records.stored)
        assertEquals(1030L, records.download?.packageBytes)
    }

    @Test
    fun cancellationBeforeCommitLeavesVerifiedPackageUntouched() = runTest {
        val records = Records(original)
        launch {
            cancel()
            records.commitLayerPresentation(original, updated) { fail("Unexpected file replacement") }
        }.join()
        assertEquals(original, records.stored)
    }

    @Test
    fun failedReplacementLeavesVerificationPending() = runTest {
        val records = Records(original)
        assertFailsWith<IllegalStateException> {
            records.commitLayerPresentation(original, updated) { error("File unavailable") }
        }
        assertEquals(original.copy(needsVerification = true), records.stored)
    }

    @Test
    fun commitWithoutDownloadPreservesEarlierVerificationRequirement() = runTest {
        val dirty = original.copy(needsVerification = true)
        val records = Records(dirty)
        records.download = null
        records.resumeJobRead.complete(Unit)
        records.commitLayerPresentation(dirty, updated) { 1030L }
        assertEquals(
            dirty.copy(manifestJson = PackageManifestCodec.encode(updated), sizeBytes = 1030, updatedAtEpochMillis = 5),
            records.stored
        )
        assertNull(records.download)
    }

    private class Records(var stored: PackageRecord) : PackageDao() {
        var download: DownloadJobRecord? = DownloadJobRecord("job", stored.id, "{}", "COMPLETED", 1, 1, packageBytes = stored.sizeBytes)
        val jobRequested = CompletableDeferred<Unit>()
        val resumeJobRead = CompletableDeferred<Unit>()

        override suspend fun job(packageId: String): DownloadJobRecord? {
            jobRequested.complete(Unit)
            resumeJobRead.await()
            return download
        }

        override suspend fun get(id: String) = stored
        override suspend fun putPackage(record: PackageRecord) { stored = record }
        override suspend fun updateJob(record: DownloadJobRecord) { download = record }
        override suspend fun insertPackage(record: PackageRecord) = error("unused")
        override suspend fun insertJob(record: DownloadJobRecord) = error("unused")
        override suspend fun putPreferences(record: PackagePreferencesRecord) = error("unused")
        override suspend fun preferences(id: String) = error("unused")
        override suspend fun all() = error("unused")
        override suspend fun delete(id: String) = error("unused")
        override fun observe(id: String) = error("unused")
        override fun observeJob(id: String) = error("unused")
        override fun observeUnfinishedJobs() = error("unused")
        override fun page(
            name: String, states: List<String>, allStates: Boolean, favouritesOnly: Boolean,
            firstPage: Boolean, updated: Long, id: String, count: Int,
        ) = error("unused")
    }
}
