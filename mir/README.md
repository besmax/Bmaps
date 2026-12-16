# Mir

Mir is an independent Gradle build. Its JVM test support module uses the Maven coordinates `bes.max.mir:mir-test-support:0.1.0-SNAPSHOT`. Mir owns its settings, convention build and version catalog.

## Standalone host check

Use Gradle 9.3.1 on `PATH` and set `JAVA_HOME` to a JDK 21 installation. Run the standalone smoke check from the Mir directory.

```sh
gradle -I verification/bootstrap.init.gradle.kts :mirStandaloneSmoke --no-configuration-cache
```

The check verifies the module's coordinates, its JVM convention and its test dependency graph. To verify isolation, copy the Mir directory outside Bmaps, excluding Gradle caches and build outputs, and run the same command from that copy. The build requires only Gradle and the JDK.

## Bmaps composite check

Run the composite smoke check from the Bmaps root.

```sh
./gradlew -I mir/verification/bootstrap.init.gradle.kts :mirCompositeSmoke --configure-on-demand --no-configuration-cache
```

The check requests the Maven coordinates in an isolated configuration and verifies that Gradle selected `:mir-test-support` from the `:mir` included build. Bmaps product modules have no Mir dependency. The check resolves the JVM dependency graph without assembling the application.

## Raster comparison fixtures

From the Bmaps root, run the focused JVM tests and export the assets to a new or empty directory. The tests compile the exporter.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -p mir :mir-test-support:test --tests '*RasterFixture*' --offline --console=plain
/opt/homebrew/opt/openjdk@21/bin/java -cp mir/mir-test-support/build/classes/java/main \
  bes.max.mir.fixtures.RasterFixtureExporter /tmp/mir-raster-fixtures
```

Copy the exported directory into an Android or iOS comparison host as test assets, preserving relative paths. The bundle contains standard PNGs and a UTF-8 `coverage.json` manifest. The Java exporter also exposes `RasterFixtureExporter.export(Path)` to JVM callers.

Manifest version 1 describes the 96 × 64 `local.png` in top-left-origin image pixels. Each tile set uses Web Mercator XYZ with a top-left origin and a 2^z × 2^z matrix. One 64 × 64 PNG spans each covered tile. Each layer lists its available `[z,x,y]` coordinates, with PNG paths of the form `<tile-set>/<layer>/<z>/<x>/<y>.png`. Draw layers in manifest order from bottom to top using source-over alpha. Unlisted coordinates have no source tile. A listed, fully transparent tile still has coverage. When `wrapX` is true, normalize x modulo 2^z before checking coverage.

| Asset | Coverage and pixel features |
| --- | --- |
| `local.png` | Opaque synthetic landscape with a sky, sun, hill and road. |
| `dense/grid` | Complete levels 0–2 with one-pixel lines every 20 source pixels, measured from the level origin across tile edges. |
| `dense/tint` and `dense/labels` | Level 1 overlays with a rectangle at alpha 128 and a sharp, two-pixel-scale `MIR` bitmap. Both cross the boundary between the two northern tiles. The southwest tint tile is fully transparent. |
| `sparse/base` | Two horizontally adjacent tiles starting at the matrix center at levels 8, 11, 14 and 17. Each tile has a white diagonal cross over a level- and column-dependent opaque color. |
| `date-line/base` | Level 2 row 1 in columns 3 and 0, with a red stripe spanning the antimeridian and horizontal color bands that meet across the seam. |

The host tests freeze SHA-256 checksums of decoded, row-major ARGB bytes. This keeps pixel verification independent of the PNG encoder's compression choices.
