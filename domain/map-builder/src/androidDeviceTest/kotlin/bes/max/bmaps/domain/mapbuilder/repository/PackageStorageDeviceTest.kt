/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.mapbuilder.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import bes.max.bmaps.core.database.PackageDatabase
import bes.max.bmaps.core.database.packageDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PackageStorageDeviceTest {
    private val scenarios = PackageStorageScenarios { path ->
        packageDatabase(Room.databaseBuilder<PackageDatabase>(InstrumentationRegistry.getInstrumentation().targetContext, path))
    }

    @Test fun verifiedRestartSkipsTileScanAndManualVerificationFindsDamage() = runBlocking { scenarios.verifiedRestartSkipsTileScanAndManualVerificationFindsDamage() }
    @Test fun dirtyReadyPackageIsDeeplyCheckedAndRecovered() = runBlocking { scenarios.dirtyReadyPackageIsDeeplyCheckedAndRecovered() }
    @Test fun cancelledFullVerificationPreservesTrustAndReleasesResources() = runBlocking { scenarios.cancelledFullVerificationPreservesTrustAndReleasesResources() }
    @Test fun generatedElevationLayerReplacementAndSizeAccounting() = runBlocking { scenarios.generatedElevationLayerReplacementAndSizeAccounting() }
    @Test fun vectorMbTilesRoundTrip() = runBlocking { scenarios.vectorMbTilesRoundTrip() }
    @Test fun transferRoundTripAndInterruptedImport() = runBlocking { scenarios.transferRoundTripAndInterruptedImport() }
    @Test fun disabledLayerLimitPreservesOversizedTileAndCountsAllAssets() = runBlocking { scenarios.disabledLayerLimitPreservesOversizedTileAndCountsAllAssets() }
    @Test fun elevationIsRequiredAndSurvivesRestart() = runBlocking { scenarios.elevationIsRequiredAndSurvivesRestart() }
    @Test fun annotationsSurviveRestartAndStayIsolated() = runBlocking { scenarios.annotationsSurviveRestartAndStayIsolated() }
    @Test fun layerConfigurationSurvivesReopening() = runBlocking { scenarios.layerConfigurationSurvivesReopening() }
    @Test fun recoverAndReopen() = runBlocking { scenarios.recoverAndReopen() }
    @Test fun reconcilePromotionAndMissingAssets() = runBlocking { scenarios.reconcilePromotionAndMissingAssets() }
    @Test fun paginationAndWriteRollback() = runBlocking { scenarios.paginationAndWriteRollback() }
    @Test fun elevationCommitRejectsInsufficientFootprint() = runBlocking { scenarios.elevationCommitRejectsInsufficientFootprint() }

}
