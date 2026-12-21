/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.nio.file.Files
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class OfflineTiltTest {
    @Test fun tiltIsOptInAndIndependentOfRotation() = runTest {
        val directory = Files.createTempDirectory("bmaps-tilt").toFile()
        val file = directory.resolve("test.preferences_pb")
        try {
            suspend fun open(block: suspend (UserPreferencesRepository) -> Unit) {
                val job = SupervisorJob()
                val scope = CoroutineScope(job + Dispatchers.IO)
                try {
                    block(DataStoreUserPreferences(PreferenceDataStoreFactory.create(scope = scope) { file }))
                } finally {
                    job.cancelAndJoin()
                }
            }
            open {
                assertFalse(it.preferences.first().offlineMapTilt)
                it.setOfflineMapTilt(true)
                it.setOfflineMapRotation(false)
            }
            open {
                assertTrue(it.preferences.first().offlineMapTilt)
                it.setOfflineMapTilt(false)
                assertFalse(it.preferences.first().offlineMapTilt)
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
