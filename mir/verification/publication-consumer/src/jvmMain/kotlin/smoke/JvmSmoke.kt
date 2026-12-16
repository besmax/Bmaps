/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package smoke

import bes.max.mir.CameraCommand
import bes.max.mir.fixtures.RasterFixtureExporter
import java.nio.file.Files
import javax.imageio.ImageIO

fun main() {
    check(CameraCommand.Pan(2.0, -3.0).dyPixels == -3.0)

    val output = Files.createTempDirectory("mir-fixtures").toFile()
    try {
        RasterFixtureExporter.export(output.toPath())
        val image = ImageIO.read(output.resolve("local.png"))
        check(image.width == 96 && image.height == 64)
        check(output.resolve("coverage.json").isFile)
    } finally {
        output.deleteRecursively()
    }
}
