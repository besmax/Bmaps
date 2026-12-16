/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.fixtures;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

public class RasterFixtureTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private Path output;

    @Before
    public void exportFixtures() throws IOException {
        output = temporaryFolder.newFolder().toPath();
        RasterFixtureExporter.export(output);
    }

    @Test
    public void manifestDescribesTileMatricesAndLayerCoverage() throws IOException {
        assertEquals("""
                {
                  "version": 1,
                  "local": {"path": "local.png", "width": 96, "height": 64},
                  "tileSets": [
                    {
                      "id": "dense", "scheme": "web-mercator-xyz", "tileSize": 64, "wrapX": false,
                      "layers": [
                        {"id": "grid", "tiles": [[0,0,0],[1,0,0],[1,0,1],[1,1,0],[1,1,1],[2,0,0],[2,0,1],[2,0,2],[2,0,3],[2,1,0],[2,1,1],[2,1,2],[2,1,3],[2,2,0],[2,2,1],[2,2,2],[2,2,3],[2,3,0],[2,3,1],[2,3,2],[2,3,3]]},
                        {"id": "tint", "tiles": [[1,0,0],[1,0,1],[1,1,0]]},
                        {"id": "labels", "tiles": [[1,0,0],[1,1,0]]}
                      ]
                    },
                    {
                      "id": "sparse", "scheme": "web-mercator-xyz", "tileSize": 64, "wrapX": false,
                      "layers": [
                        {"id": "base", "tiles": [[8,128,128],[8,129,128],[11,1024,1024],[11,1025,1024],[14,8192,8192],[14,8193,8192],[17,65536,65536],[17,65537,65536]]}
                      ]
                    },
                    {
                      "id": "date-line", "scheme": "web-mercator-xyz", "tileSize": 64, "wrapX": true,
                      "layers": [
                        {"id": "base", "tiles": [[2,0,1],[2,3,1]]}
                      ]
                    }
                  ]
                }
                """, Files.readString(output.resolve("coverage.json")));
    }

    @Test
    public void exportsOnlyCoveredTilesIncludingTransparentCoverage() throws IOException {
        Set<String> expected = new HashSet<>(List.of("coverage.json", "local.png"));
        expected.addAll(gridTiles());
        expected.addAll(sparseTiles());
        expected.addAll(dateLineTiles());
        expected.addAll(tintTiles());
        expected.addAll(labelTiles());

        Set<String> actual = new HashSet<>();
        try (var files = Files.walk(output)) {
            files.filter(Files::isRegularFile)
                    .forEach(file -> actual.add(output.relativize(file).toString().replace(java.io.File.separatorChar, '/')));
        }
        assertEquals(expected, actual);
        assertFalse(Files.exists(output.resolve("sparse/base/9/256/256.png")));
        assertFalse(Files.exists(output.resolve("sparse/base/8/128/129.png")));
        assertFalse(Files.exists(output.resolve("date-line/base/2/1/1.png")));
        assertFalse(Files.exists(output.resolve("date-line/base/2/4/1.png")));
        assertFalse(Files.exists(output.resolve("dense/tint/1/1/1.png")));
    }

    @Test
    public void decodedPngsMatchFrozenPixelChecksums() throws Exception {
        // Frozen from an independent Python reference that painted whole images before slicing tiles.
        assertPixels("52f5d24aa8f60e106259c7f4b5bcd3e31b73f98fe4d20a5c0f3f080328ed56c0",
                List.of("local.png"), 96, 64);
        assertPixels("155aa281fc4a45bce5846a06c6167a97f7cbae91e6f9355ecbf0c9c6e48fb434",
                gridTiles(), 64, 64);
        assertPixels("b481bf53064530afc80dbaf5bc484d0f88e9a380ad09d44c56250b7d97cd3602",
                sparseTiles(), 64, 64);
        assertPixels("70ac59c2978071e95648576099616fbbdca5fea1f49a1c40831042154b8b51c8",
                dateLineTiles(), 64, 64);
        assertPixels("92aa3e8b4a90a268b9e42c9a45686d2418b33a12149e52ccb055be1d8e3370ac",
                tintTiles(), 64, 64);
        assertPixels("86ba5ce3d2dba14b9d5bf59506900ff46575e11da26831e945bf152cfbe3e6fd",
                labelTiles(), 64, 64);
    }

    @Test
    public void gridAndLabelsContinueAcrossTileEdgesWithExactAlpha() throws IOException {
        var gridWest = readPng("dense/grid/1/0/0.png");
        var gridEast = readPng("dense/grid/1/1/0.png");
        assertEquals(0xff141414, gridWest.getRGB(60, 19));
        assertEquals(0xfffafafa, gridWest.getRGB(63, 19));
        assertEquals(0xfffafafa, gridEast.getRGB(0, 19));
        assertEquals(0xff141414, gridEast.getRGB(16, 19));
        assertEquals(0xff141414, gridEast.getRGB(0, 20));

        var labelWest = readPng("dense/labels/1/0/0.png");
        var labelEast = readPng("dense/labels/1/1/0.png");
        assertEquals(0x00000000, labelWest.getRGB(57, 20));
        assertEquals(0xff161616, labelWest.getRGB(58, 20));
        assertEquals(0xff161616, labelWest.getRGB(63, 24));
        assertEquals(0x00000000, labelEast.getRGB(0, 24));
        assertEquals(0xff161616, labelEast.getRGB(2, 24));

        var tint = readPng("dense/tint/1/1/0.png");
        assertEquals(0x8040a0ff, tint.getRGB(15, 31));
        assertEquals(0x00000000, tint.getRGB(16, 31));
        assertEquals(0x00000000, readPng("dense/tint/1/0/1.png").getRGB(32, 32));

        var dateWest = readPng("date-line/base/2/3/1.png");
        var dateEast = readPng("date-line/base/2/0/1.png");
        assertEquals(0xffff5030, dateWest.getRGB(63, 31));
        assertEquals(0xffff5030, dateEast.getRGB(0, 31));
        assertEquals(0xff25778d, dateWest.getRGB(61, 31));
        assertEquals(0xff174b67, dateEast.getRGB(2, 32));
    }

    private void assertPixels(String expected, List<String> paths, int width, int height) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        for (String path : paths) {
            var image = readPng(path);
            assertEquals(path, width, image.getWidth());
            assertEquals(path, height, image.getHeight());
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = image.getRGB(x, y);
                    digest.update((byte) (argb >>> 24));
                    digest.update((byte) (argb >>> 16));
                    digest.update((byte) (argb >>> 8));
                    digest.update((byte) argb);
                }
            }
        }
        assertEquals(paths.getFirst(), expected, HexFormat.of().formatHex(digest.digest()));
    }

    private BufferedImage readPng(String path) throws IOException {
        var image = ImageIO.read(output.resolve(path).toFile());
        assertNotNull(path, image);
        return image;
    }

    private static List<String> gridTiles() {
        var paths = new ArrayList<String>();
        for (int z = 0; z <= 2; z++) {
            for (int x = 0; x < 1 << z; x++) {
                for (int y = 0; y < 1 << z; y++) {
                    paths.add("dense/grid/%d/%d/%d.png".formatted(z, x, y));
                }
            }
        }
        return paths;
    }

    private static List<String> sparseTiles() {
        return List.of("sparse/base/8/128/128.png", "sparse/base/8/129/128.png",
                "sparse/base/11/1024/1024.png", "sparse/base/11/1025/1024.png",
                "sparse/base/14/8192/8192.png", "sparse/base/14/8193/8192.png",
                "sparse/base/17/65536/65536.png", "sparse/base/17/65537/65536.png");
    }

    private static List<String> dateLineTiles() {
        return List.of("date-line/base/2/0/1.png", "date-line/base/2/3/1.png");
    }

    private static List<String> tintTiles() {
        return List.of("dense/tint/1/0/0.png", "dense/tint/1/0/1.png", "dense/tint/1/1/0.png");
    }

    private static List<String> labelTiles() {
        return List.of("dense/labels/1/0/0.png", "dense/labels/1/1/0.png");
    }
}
