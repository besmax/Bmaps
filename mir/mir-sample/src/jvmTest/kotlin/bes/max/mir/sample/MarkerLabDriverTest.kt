/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

import kotlin.test.Test
import kotlin.test.assertEquals

class MarkerLabDriverTest {
    @Test
    fun composeOwnsScaleAndAlphaOnlyAndHandOffStartsAtVisibleValues() {
        val driver = LabDriver()
        val pin = LabPin(50f, 100f)
        pin.move(150f, 200f)
        driver.sample(pin, 100, composeProgress = 0.8f)
        assertEquals(0.15625f, pin.pose.opacity)
        driver.switch(pin)
        val start = pin.pose
        driver.sample(pin, 0, composeProgress = 0f)
        assertEquals(start, pin.pose)
        driver.sample(pin, 200, composeProgress = 0.25f)
        assertEquals((start.x + 150f) / 2, pin.pose.x)
        assertEquals(start.scale + (1f - start.scale) * 0.25f, pin.pose.scale)
        assertEquals(start.opacity + (1f - start.opacity) * 0.25f, pin.pose.opacity)
        val interrupted = pin.pose
        driver.switch(pin)
        driver.sample(pin, 0, composeProgress = 1f)
        assertEquals(interrupted, pin.pose)
        driver.sample(pin, 400, composeProgress = 0f)
        assertEquals(1f, pin.pose.opacity)
        assertEquals(150f, pin.pose.x)
    }

    @Test
    fun countersSeparateCommitsChangedPropertiesAndCacheMisses() {
        val driver = LabDriver()
        val initial = MarkerPose(1f, 2f, 1f, 1f, 0f)
        driver.committed(initial)
        driver.committed(initial)
        driver.committed(initial.copy(scale = 2f, opacity = 0.5f))
        driver.committed(initial.copy(x = 8f, scale = 2f, opacity = 0.5f))
        assertEquals(3L, driver.recompositions)
        assertEquals(2L, driver.propertyUpdates)
        assertEquals(3L, driver.stats(3).fills)
        assertEquals(3L, driver.stats(3).fills)
    }

    @Test
    fun viewportKeepsTheSameFlightAndVisibilityThroughRemeasurement() {
        val viewport = LabViewport()
        viewport.resize(100, 100)
        val pin = viewport.pin
        pin.move(80f, 60f)
        pin.sample(200)
        val middle = pin.pose
        viewport.resize(0, 0)
        viewport.resize(200, 300)
        assertEquals(pin, viewport.pin)
        assertEquals(middle.copy(x = middle.x * 2, y = middle.y * 3), pin.pose)
        pin.sample(400)
        assertEquals(160f, pin.pose.x)
        assertEquals(180f, pin.pose.y)
        pin.show(false)
        pin.sample(400)
        viewport.resize(120, 100)
        assertEquals(false, viewport.pin.visible)
        assertEquals(0f, viewport.pin.pose.opacity)
    }

    @Test
    fun driverObservesRealGalleryFillsSeparatelyFromOuterCommits() {
        val driver = LabDriver()
        val gallery = LabGallery<String>(64)
        repeat(2) {
            gallery.frame().forEach { gallery.image(it.slot) { key -> key.key } }
            driver.screenCommitted()
            assertEquals(3L, driver.stats(gallery.fills).fills)
        }
        assertEquals(1L, driver.stats(gallery.fills).screenRecompositions)
        assertEquals(0L, driver.recompositions)
    }
}
