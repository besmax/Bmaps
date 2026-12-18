/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.domain.mapbuilder.repository

import androidx.room.Room
import bes.max.bmaps.core.database.PackageDatabase
import bes.max.bmaps.core.database.packageDatabase
import kotlin.test.Test
import kotlinx.coroutines.runBlocking

class PackageStorageIosTest {
    private val scenarios = PackageStorageScenarios { path ->
        packageDatabase(Room.databaseBuilder<PackageDatabase>(name = path))
    }

    @Test fun verifiedRestartSkipsTileScanAndManualVerificationFindsDamage() = runBlocking { scenarios.verifiedRestartSkipsTileScanAndManualVerificationFindsDamage() }
    @Test fun dirtyReadyPackageIsDeeplyCheckedAndRecovered() = runBlocking { scenarios.dirtyReadyPackageIsDeeplyCheckedAndRecovered() }
    @Test fun cancelledFullVerificationPreservesTrustAndReleasesResources() = runBlocking { scenarios.cancelledFullVerificationPreservesTrustAndReleasesResources() }
    @Test fun generatedElevationLayerReplacementAndSizeAccounting() = runBlocking { scenarios.generatedElevationLayerReplacementAndSizeAccounting() }
    @Test fun vectorDownloadReopensWithoutNetwork() = runBlocking { scenarios.vectorDownloadReopensWithoutNetwork() }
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
