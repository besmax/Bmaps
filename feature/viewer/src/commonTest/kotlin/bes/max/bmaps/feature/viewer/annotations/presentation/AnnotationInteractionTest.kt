/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.compose.ui.unit.IntSize
import bes.max.bmaps.core.datastore.*
import bes.max.bmaps.core.mapengine.*
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.MapController
import bes.max.bmaps.domain.mapbuilder.annotations.Annotation
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationElevationResolver
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationKind
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationPage
import bes.max.bmaps.domain.mapbuilder.annotations.AnnotationRepository
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AnnotationInteractionTest {
    @Test
    fun hidingLayerClearsMovementAndDoesNotRestoreItOnReload() = withEditor { editor ->
        editor.select("a")
        editor.moveObject("a")
        assertTrue(editor.state.value.hasMovingObject)
        editor.visibility(AnnotationKind.MARKER, false)
        editor.retry()
        runCurrent()
        editor.visibility(AnnotationKind.MARKER, true)
        assertNull(editor.state.value.activeObjectId)
        editor.select("b")
        editor.confirmDelete("b", true)
        assertTrue(editor.state.value.objectUi("b")?.deleteConfirmation == true)
        editor.select("a")
        assertNull(editor.state.value.objectUi("b"))
        assertFalse(editor.state.value.hasMovingObject)
    }

    @Test
    fun completedClusterWithoutZoomCannotCancelLaterCameraCommand() = withEditor { editor ->
        val pyramid = TilePyramid(ZoomRange(0, 1))
        val camera = MapCameraSnapshot(
            1, pyramid, MapViewport(), MapWindow(0.0, 0.0, 1.0, 1.0), IntSize(400, 400), 1.0, 4.0
        )
        editor.cameraChanged(pyramid, camera, 1f)
        val controller = MapController()
        val cluster = AnnotationHit.Cluster(listOf("a", "b"), editor.state.value.overlayRevision)
        editor.clickOverlay(cluster, MapPoint(0.5, 0.5), controller)
        editor.state.first { it.clusterMembers.size == 2 }
        controller.moveTo(camera.session, 123, MapViewport())
        editor.cancelExpansion()
        val result = async { controller.results.first() }
        runCurrent()
        assertFalse(result.isCompleted)
        result.cancelAndJoin()
    }

    private fun withEditor(block: suspend TestScope.(AnnotationEditorViewModel) -> Unit) = runTest {
        withAnnotationOwner { owner ->
            val editor = AnnotationEditorViewModel(Objects, Preferences, AnnotationElevationResolver { _, values -> values })
            owner.attach(editor)
            editor.open(PackageId("map"))
            runCurrent()
            block(editor)
        }
    }

    private object Objects : AnnotationRepository {
        private val items = listOf("a", "b").map {
            Annotation(it, AnnotationKind.MARKER, listOf(GeographicCoordinate(0.0, 0.0)))
        }

        override suspend fun annotations(packageId: PackageId, bounds: BoundingBox?, after: String?) =
            PackageResult.Success(AnnotationPage(items, null))

        override suspend fun saveAnnotations(packageId: PackageId, annotations: List<Annotation>) = error("Unexpected save")
        override suspend fun deleteAnnotation(packageId: PackageId, id: String) = error("Unexpected delete")
    }

    private object Preferences : UserPreferencesRepository {
        override val preferences = flowOf(UserPreferences())

        override suspend fun setTheme(theme: ThemePreference) = Unit
        override suspend fun setClusterMapObjects(enabled: Boolean) = Unit
        override suspend fun setCoordinateFormat(format: CoordinateFormat) = Unit
        override suspend fun setDefaultCoordinateSystem(identifier: String) = Unit
        override suspend fun setDisplayPreferences(
            theme: ThemePreference,
            clusterMapObjects: Boolean,
            coordinateFormat: CoordinateFormat,
            defaultCoordinateSystem: String,
        ) = Unit
    }
}
