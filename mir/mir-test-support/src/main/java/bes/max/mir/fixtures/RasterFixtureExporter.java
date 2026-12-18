/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.fixtures;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Exports the shared raster comparison assets for native hosts. */
public final class RasterFixtureExporter {
    private static final int TILE_SIZE = 64;
    private static final int LOCAL_WIDTH = 96;
    private static final int LOCAL_HEIGHT = 64;

    private RasterFixtureExporter() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: RasterFixtureExporter <output-directory>");
        }
        export(Path.of(args[0]));
    }

    /** Writes a fixture bundle to a new or empty directory. */
    public static void export(Path output) throws IOException {
        Files.createDirectories(output);
        try (var entries = Files.list(output)) {
            if (entries.findAny().isPresent()) {
                throw new IOException("Fixture output directory must be empty: " + output);
            }
        }

        writePng(output.resolve("local.png"), LOCAL_WIDTH, LOCAL_HEIGHT, RasterFixturePixels::landscape);
        for (TileSet tileSet : TILE_SETS) {
            for (Layer layer : tileSet.layers()) {
                for (Tile tile : layer.tiles()) {
                    int left = tile.x() * TILE_SIZE;
                    int top = tile.y() * TILE_SIZE;
                    Path path = output.resolve(tileSet.id()).resolve(layer.id())
                            .resolve(Integer.toString(tile.z())).resolve(Integer.toString(tile.x()))
                            .resolve(tile.y() + ".png");
                    writePng(path, TILE_SIZE, TILE_SIZE,
                            (x, y) -> layer.pixels().argb(tile, left + x, top + y));
                }
            }
        }
        Files.writeString(output.resolve("coverage.json"), manifest());
    }

    private static void writePng(Path path, int width, int height, Pixels pixels) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, pixels.argb(x, y));
            }
        }
        Files.createDirectories(path.getParent());
        if (!ImageIO.write(image, "png", path.toFile())) {
            throw new IOException("PNG writer unavailable");
        }
    }

    private static List<Tile> denseTiles() {
        var tiles = new ArrayList<Tile>();
        for (int z = 0; z <= 2; z++) {
            int side = 1 << z;
            for (int x = 0; x < side; x++) {
                for (int y = 0; y < side; y++) {
                    tiles.add(new Tile(z, x, y));
                }
            }
        }
        return List.copyOf(tiles);
    }

    private static List<Tile> sparseTiles() {
        var tiles = new ArrayList<Tile>();
        for (int z : new int[]{8, 11, 14, 17}) {
            int center = 1 << (z - 1);
            tiles.add(new Tile(z, center, center));
            tiles.add(new Tile(z, center + 1, center));
        }
        return List.copyOf(tiles);
    }

    private static String manifest() {
        return String.format(Locale.ROOT, """
                {
                  "version": 1,
                  "local": {"path": "local.png", "width": %d, "height": %d},
                  "tileSets": [
                %s
                  ]
                }
                """, LOCAL_WIDTH, LOCAL_HEIGHT,
                TILE_SETS.stream().map(RasterFixtureExporter::tileSetJson).collect(Collectors.joining(",\n")));
    }

    private static String tileSetJson(TileSet tileSet) {
        return String.format(Locale.ROOT, """
                    {
                      "id": "%s", "scheme": "web-mercator-xyz", "tileSize": %d, "wrapX": %b,
                      "layers": [
                %s
                      ]
                    }""", tileSet.id(), TILE_SIZE,
                tileSet.wrapX(), tileSet.layers().stream().map(RasterFixtureExporter::layerJson)
                        .collect(Collectors.joining(",\n")));
    }

    private static String layerJson(Layer layer) {
        String tiles = layer.tiles().stream()
                .map(tile -> "[" + tile.z() + "," + tile.x() + "," + tile.y() + "]")
                .collect(Collectors.joining(","));
        return "        {\"id\": \"" + layer.id() + "\", \"tiles\": [" + tiles + "]}";
    }

    private static final List<TileSet> TILE_SETS = List.of(
            new TileSet("dense", false, List.of(
                    new Layer("grid", denseTiles(), (tile, x, y) -> RasterFixturePixels.grid(x, y)),
                    new Layer("tint", List.of(new Tile(1, 0, 0), new Tile(1, 0, 1), new Tile(1, 1, 0)),
                            (tile, x, y) -> RasterFixturePixels.tint(x, y)),
                    new Layer("labels", List.of(new Tile(1, 0, 0), new Tile(1, 1, 0)),
                            (tile, x, y) -> RasterFixturePixels.label(x, y)))),
            new TileSet("sparse", false, List.of(
                    new Layer("base", sparseTiles(), (tile, x, y) ->
                            RasterFixturePixels.sparse(tile.z(), tile.x(), x % TILE_SIZE, y % TILE_SIZE)))),
            new TileSet("date-line", true, List.of(
                    new Layer("base", List.of(new Tile(2, 0, 1), new Tile(2, 3, 1)), (tile, x, y) ->
                            RasterFixturePixels.dateLine(x, y % TILE_SIZE, TILE_SIZE << tile.z())))));

    private record Tile(int z, int x, int y) {
    }

    private record TileSet(String id, boolean wrapX, List<Layer> layers) {
    }

    private record Layer(String id, List<Tile> tiles, TilePixels pixels) {
    }

    private interface Pixels {
        int argb(int x, int y);
    }

    private interface TilePixels {
        int argb(Tile tile, int x, int y);
    }
}
