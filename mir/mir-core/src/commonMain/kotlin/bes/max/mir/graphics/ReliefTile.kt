/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.graphics

import kotlin.math.*

/**
 * Directional light for a north-up surface.
 * @property azimuth Clockwise degrees from north.
 * @property altitude Degrees above the horizon in 0..90.
 * @property ambient Minimum brightness in 0..1.
 */
data class ReliefLight(val azimuth: Double, val altitude: Double, val ambient: Double = .2) {
    init { require(azimuth.isFinite() && altitude in 0.0..90.0 && ambient in 0.0..1.0) }

    internal fun packed() = intArrayOf(-3, (((azimuth%360+360)%360)*1000).roundToInt()%360000,
        (altitude*1000).roundToInt(), (ambient*1000).roundToInt(), 0)
}

/**
 * Immutable normal map for a regular height grid. Compute once off the render thread.
 * @param width Interior sample columns.
 * @param height Interior sample rows.
 * @param samples Row-major grid with a one-sample halo on all sides. Nonfinite values are missing.
 * @param spacingX Eastward sample spacing in the height unit, including projection scale.
 * @param spacingY Southward sample spacing in the height unit, including projection scale.
 */
class ReliefTile(width: Int, height: Int, samples: FloatArray, spacingX: Double, spacingY: Double) {
    /** Linear RGB encodes east, south and up. Alpha is zero for invalid five-point stencils. */
    val normals: TextureImage

    init {
        require(width in 1..65535 && height in 1..65535 && width.toLong()*height <= 2_097_152)
        require(samples.size.toLong() == (width+2L)*(height+2L))
        require(spacingX.isFinite() && spacingX > 0 && spacingY.isFinite() && spacingY > 0)
        val stride = width+2
        val bytes = ByteArray(width*height*4)
        for (y in 0 until height) for (x in 0 until width) {
            val i = (y+1)*stride+x+1
            if (!samples[i].isFinite()) continue
            val east = (samples[i-1].toDouble()-samples[i+1])*.5/spacingX
            val south = (samples[i-stride].toDouble()-samples[i+stride])*.5/spacingY
            if (!east.isFinite() || !south.isFinite()) continue
            val length = hypot(hypot(east,south),1.0)
            val index = (y*width+x)*4
            bytes[index] = encode(east/length)
            bytes[index+1] = encode(south/length)
            bytes[index+2] = encode(1.0/length)
            bytes[index+3] = -1
        }
        normals = TextureImage(width,height,bytes)
    }

    /** Places the interior at clockwise corners [xy] with [opacity] for [withRelief]. */
    fun quad(xy: FloatArray, opacity: Float = 1f): TexturedQuad = TexturedQuad(normals,xy,opacity)

    /** CPU fallback at texel centers using the same quantized [light] and normals as bgfx. */
    fun shade(light: ReliefLight): TextureImage {
        val params = light.packed()
        val azimuth = params[1]*PI/180000
        val altitude = params[2]*PI/180000
        val ambient = params[3]/1000.0
        val east = sin(azimuth)*cos(altitude)
        val south = -cos(azimuth)*cos(altitude)
        val up = sin(altitude)
        val bytes = normals.rgba.copyOf()
        fun component(i: Int) = (bytes[i].toInt() and 255)/127.5-1.0
        for (i in bytes.indices step 4) {
            if (bytes[i+3] == 0.toByte()) continue
            val x = component(i)
            val y = component(i+1)
            val z = component(i+2)
            val diffuse = ((east*x+south*y+up*z)/sqrt(x*x+y*y+z*z)).coerceIn(0.0,1.0)
            val value = ((ambient+(1-ambient)*diffuse)*255).roundToInt().toByte()
            bytes[i] = value
            bytes[i+1] = value
            bytes[i+2] = value
        }
        return TextureImage(normals.width,normals.height,bytes)
    }

    private fun encode(normal: Double) = ((normal+1)*127.5).roundToInt().toByte()
}

/**
 * Appends [tiles] from [ReliefTile.quad] under [light]. Changing the light reuses resident normal maps.
 * Submit through the composed bgfx path. For a CPU-only host substitute [ReliefTile.shade] textures.
 */
fun GraphicsFrame.withRelief(tiles: List<TexturedQuad>, light: ReliefLight): ComposedFrame {
    require(tiles.isNotEmpty() && tiles.size <= 10000-draws.size)
    require(tiles.all { it.image.preview == null && !it.image.quadrantAtlas && it.image.indexed == null })
    val frame = copy(draws = draws+tiles)
    val words = intArrayOf(draws.size,frame.draws.size,255,0,0) + light.packed()
    return ComposedFrame(frame,words)
}
