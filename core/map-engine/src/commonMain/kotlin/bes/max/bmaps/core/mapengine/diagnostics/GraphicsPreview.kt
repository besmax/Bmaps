/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.diagnostics

import bes.max.bmaps.core.mapengine.render.texture
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.render.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.render.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.render.MirPixels
import bes.max.bmaps.core.mapengine.render.MirSlotCache
import bes.max.bmaps.core.mapengine.terrain.FieldTerrain
import bes.max.bmaps.core.mapengine.terrain.TerrainFace
import bes.max.bmaps.core.mapengine.terrain.TerrainPreview
import androidx.compose.ui.geometry.Offset
import bes.max.mir.*
import bes.max.mir.graphics.*
import kotlin.math.*

enum class MapGraphicsMode { Off, Glow, Heatmap, Divider, Lens, Relief, Perspective, Terrain, City, Flight }

val MapGraphicsMode.tilted get() = when (this) {
    MapGraphicsMode.Perspective, MapGraphicsMode.Terrain, MapGraphicsMode.City, MapGraphicsMode.Flight -> true
    else -> false
}

data class MapGraphicsHandle(val mode: MapGraphicsMode, val x: Float, val y: Float, val width: Int, val height: Int,
    val view: PerspectiveView? = null, val surface: TerrainSurface? = null)

internal fun MapCameraSnapshot.overlayCamera(preview: LabGraphicsPreview?): MapCameraSnapshot {
    if (preview !is GraphicsPreview || !preview.tilted) return this
    return copy(pitch = preview.pitch, terrain = preview.terrainField, elevatedSurface = preview.elevatedSurface)
}

internal fun MapGraphicsHandle?.tilePixel(pixel: Offset): ScenePoint? {
    val screen = ScenePoint(pixel.x.toDouble(), pixel.y.toDouble())
    val mesh = this?.surface
    if (mesh != null) return mesh.pick(screen)
    val plane = this?.view ?: return screen
    return plane.ground(screen)
}

fun MapGraphicsMode.control(width: Int, height: Int, x: Float, y: Float): MapComparison? = when (this) {
    MapGraphicsMode.Divider -> MapComparison.Divider(width * x.toDouble())
    MapGraphicsMode.Lens -> MapComparison.Lens(
        ScenePoint(width * x.toDouble(), height * y.toDouble()), max(1.0, min(width, height) * .2), 2.0,
    )
    else -> null
}

internal class GraphicsPreview(private val mode: MapGraphicsMode, private val x: Float, private val y: Float, val pitch: Int = 0,
    private val area: MapWindow? = null, private val field: FieldTerrain? = null, azimuth: Int = 315) :
    LabGraphicsPreview {
    private val lighting by lazy { field?.light(azimuth) }
    val tilted get() = mode.tilted
    val terrainField get() = field.takeIf { elevatedSurface }
    val elevatedSurface get() = mode.tilted && mode != MapGraphicsMode.Perspective
    val city get() = mode == MapGraphicsMode.City
    private class Placement(val token: Any, val window: MapWindow, val faces: List<TerrainFace>)
    @kotlin.concurrent.Volatile private var placement: Placement? = null

    fun bind(frame: MirGraphicsFrame, window: MapWindow, faces: List<TerrainFace> = emptyList()): LabGraphicsPreview {
        if (!elevatedSurface) return this
        val bound = Placement(frame.identity, window, faces)
        placement = bound
        return object : LabGraphicsPreview by this {
            override fun admit(frame: MirGraphicsFrame, cache: MirSlotCache) =
                this@GraphicsPreview.admit(frame, cache, bound)
        }
    }

    private val light = ReliefLight(360.0 * x, 90.0 * (1 - y))
    private val shaded by lazy { hills.map { it.shade(light) } }

    override fun admit(frame: MirGraphicsFrame, cache: MirSlotCache) = admit(frame, cache, placement)

    private fun admit(frame: MirGraphicsFrame, cache: MirSlotCache, placement: Placement?): CompositionPreview.Admission? {
        val start = frame.draws.size
        if (start > 9997) return null
        if (mode.tilted) {
            val view = PerspectiveView(frame.width, frame.height, pitch)
            if (mode == MapGraphicsMode.Perspective && pitch == 0) return null
            val staged = cache.stageTiles(frame)
            val background = staged.draws.firstOrNull()?.image?.takeIf {
                frame.rasterStart > 0 && it.width == 1 && it.height == 1 && it.opaque
            }
            val content = if (background == null) staged else staged.copy(
                draws = staged.draws.drop(1), rasterStart = staged.rasterStart-1, rasterEnd = staged.rasterEnd-1,
            )
            if (background != null && content.draws.isEmpty()) return null
            // Staging inserts retained tiles before the original screen overlays.
            val overlays = frame.draws.size - frame.rasterEnd
            val groundEnd = content.draws.size - overlays
            fun present(result: ComposedFrame, surface: TerrainSurface? = null): CompositionPreview.Admission? {
                val suffix = if (surface != null) content.draws.drop(groundEnd) else emptyList()
                if (suffix.size > 10000 - result.frame.draws.size) return null
                val rendered = if (background == null && suffix.isEmpty()) result else {
                    val rgb = background?.rgba ?: byteArrayOf(0x11,0x22,0x33,-1)
                    fun byte(i: Int) = rgb[i].toInt() and 255
                    val color = 0xff000000.toInt() or (byte(0) shl 16) or (byte(1) shl 8) or byte(2)
                    val split = if (surface == null && overlays > 0) groundEnd else null
                    if (suffix.isEmpty()) result.withSurfaceBackground(color, split)
                    else result.withScreenOverlays(suffix, color)
                }
                if (surface != null && !cache.fits(rendered.frame)) return null
                val handle = MapGraphicsHandle(mode, x, y, frame.width, frame.height, view, surface)
                return CompositionPreview.Admission(rendered, rendered, handle, staged)
            }
            if (mode != MapGraphicsMode.Perspective) {
                if (content.rasterEnd == 0 || mode == MapGraphicsMode.Flight && field?.hasRoute == false) return null
                val bound = placement?.takeIf { it.token === frame.identity } ?: return null
                val region = area ?: return null
                val scene = TerrainPreview(region, bound.window, view, field, lighting)
                val ground = if (overlays == 0) content else
                    content.copy(draws = content.draws.take(groundEnd), rasterEnd = groundEnd)
                val terrain = scene.surface(ground) ?: return null
                val rendered = when (mode) {
                    MapGraphicsMode.Flight -> scene.flight(terrain) ?: return null
                    MapGraphicsMode.City -> scene.city(terrain,bound.faces) ?: terrain.composition
                    else -> terrain.composition
                }
                return present(rendered, terrain)
            }
            return present(view.compose(content))
        }
        val handle = MapGraphicsHandle(mode, x, y, frame.width, frame.height)
        val control = mode.control(frame.width, frame.height, x, y)
        if (control != null) {
            val tint = MirGraphicsQuad(wash, rect(0, 0, frame.width, frame.height), 1f)
            val a = ThemeOutput(frame, frame.identity)
            val b = ThemeOutput(frame.copy(draws = frame.draws + tint), frame.identity)
            val staged = cache.stageComparison(a, b, control)
            val groups = staged.packedGroups()
            if (groups.isEmpty()) return null
            // Keep the primary raster offsets but use the pages admitted under the combined budget.
            val primary = cache.stageTiles(frame).copy(draws = staged.frame.draws.subList(0, groups[1]))
            return CompositionPreview.Admission(staged, staged, handle, primary)
        }
        val original = when (mode) {
            MapGraphicsMode.Glow -> frame.copy(draws = frame.draws + patch(frame, arrow))
                .decorateOverlay(OverlayGroup(start, start + 1), glow)
            MapGraphicsMode.Heatmap -> reference(frame).composeOverlays(emptyList())
            MapGraphicsMode.Relief -> frame.withRelief(hills.mapIndexed { i, tile -> tile.quad(area(frame, i)) }, light)
            else -> return null
        }
        val staged = original.stage(cache)
        return if (cache.fits(staged.frame)) CompositionPreview.Admission(original, staged, handle) else null
    }

    override fun reference(frame: MirGraphicsFrame): MirGraphicsFrame {
        if (frame.draws.size > 9997) return frame
        val extras = when (mode) {
            MapGraphicsMode.Glow -> listOf(patch(frame, decorated))
            MapGraphicsMode.Heatmap -> listOf(patch(frame, density))
            MapGraphicsMode.Relief -> shaded.mapIndexed { i, image -> MirGraphicsQuad(image, area(frame, i), 1f) }
            else -> return frame
        }
        return frame.copy(draws = frame.draws + extras)
    }

    private fun area(frame: MirGraphicsFrame, i: Int) =
        rect((frame.width - 240) / 2 + i * 120, (frame.height - 240) / 2, 120, 240)

    private fun patch(frame: MirGraphicsFrame, image: MirPixels) = MirGraphicsQuad(image,
        rect((frame.width - image.width) / 2, (frame.height - image.height) / 2, image.width, image.height), 1f)

    private fun rect(x: Int, y: Int, width: Int, height: Int): FloatArray {
        val l = x.toFloat()
        val t = y.toFloat()
        val r = l + width
        val b = t + height
        return floatArrayOf(l, t, r, t, r, b, l, b)
    }

    private companion object {
        val wash = MirPixels(1, 1, byteArrayOf(4, 28, 76, 80))
        val glow = LayerDecoration(24, 0xcc36eaff.toInt())
        val icon by lazy {
            VectorIcon(listOf(listOf(
                ScenePoint(.5, .04), ScenePoint(.96, .92), ScenePoint(.5, .72), ScenePoint(.04, .92),
            ))).image(192, 0xffffb433.toInt())
        }
        val arrow by lazy { icon.texture() }
        val decorated by lazy { icon.decorate(glow).image.texture() }
        val density by lazy {
            val ramp = ColorRamp(0.0 to 0x00116fff, .3 to 0xc800dbe9.toInt(),
                .6 to 0xe8ffd329.toInt(), 1.0 to 0xffff3311.toInt())
            Heatmap(70.0, 2.0, ramp).render(240, 240, listOf(
                HeatPoint(78.0, 82.0), HeatPoint(107.0, 100.0), HeatPoint(95.0, 90.0),
                HeatPoint(150.0, 138.0), HeatPoint(172.0, 164.0),
            ))
        }
        val hills by lazy {
            List(2) { tile ->
                val samples = FloatArray(122 * 242) { index ->
                    val x = index % 122 - 121 + tile * 120
                    val y = index / 122 - 121
                    if (x * x + y * y < 100) Float.NaN
                    else (80 * exp(-(x*x + y*y) / 4000.0) + 10 * sin(x / 14.0) * cos(y / 16.0)).toFloat()
                }
                ReliefTile(120, 240, samples, 1.0, 1.0)
            }
        }
    }
}
