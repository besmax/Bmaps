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

## Renderer replay and frame capture

The JVM module owns both wire formats in `bes.max.mir.replay`. `RendererReplay` and `FrameCapture` each provide `parse(String)` and `encode()`. Files are UTF-8 TSV with one record per line, literal tabs between columns, and LF output. There is no escaping or quoting. Identifiers start with an ASCII letter, digit or underscore and may also contain dots and hyphens after the first character. Reasons and checkpoint values are nonblank text without control characters. Unknown versions, unknown tags and invalid rows are rejected.

### Replay version 1

| Row | Columns after the tag |
| --- | --- |
| `MIR-REPLAY` | `1` |
| `scenario` | Scenario ID, `cold` or `warm` |
| `unsupported` | Scenario ID, reason |
| `seed` | Relative fixture asset path |
| `at` | Elapsed nanoseconds, order, event, event arguments |

The header is followed by one `scenario` or `unsupported` row. An unsupported replay ends there. A cold replay starts with an empty tile cache. A warm replay clears the cache and primes it with the listed assets in seed order before dispatch. Warm replays require at least one seed. Seeds are unique and precede the timed rows. Asset paths use slash-separated identifiers relative to the fixture root.

Replay sorts timed rows by elapsed nanoseconds and then by explicit order, both nonnegative 64-bit integers. Each pair is unique. The target receives a virtual clock at zero in `start` and reads the current event time during each synchronous callback. The clock advances without sleeping. `play` returns false for an unsupported scenario and skips callbacks.

| Event | Arguments and units |
| --- | --- |
| `set` | Center X and Y in fixture coordinates, positive screen pixels per fixture unit, absolute clockwise rotation in degrees |
| `pan` | Content displacement X and Y in screen pixels |
| `pinch` | Anchor X and Y in screen pixels, positive scale multiplier |
| `rotate` | Anchor X and Y in screen pixels, clockwise rotation delta in degrees |
| `request` | Unique request ID, relative asset path |
| `complete` | Request ID, `ready`, `missing` or `corrupt` |
| `checkpoint` | Unique checkpoint ID, expected state text |

Camera values are finite decimal numbers. Screen axes point right and down, and anchors are offsets from the viewport center. The target applies the camera inputs and supplies the state text for each checkpoint. Replay stops at the first mismatch. Every tile request has exactly one later completion in replay order. The target delivers the scripted outcome at that point and reads the fixture bytes for successful results. The difference between request and completion times models read delay.

The packaged [M02 sample](mir-test-support/src/main/resources/bes/max/mir/replay/m02-dense.tsv) uses normalized Web Mercator coordinates and paths from the exported dense pyramid. It checks state before a delayed grid tile arrives and after a missing tint tile and an injected corrupt label tile complete. The checkpoint values record the host test adapter's pixel offsets, scale, rotation, and counts of ready, missing, corrupt and pending tiles.

### Frame capture version 1

| Row | Columns after the tag |
| --- | --- |
| `MIR-CAPTURE` | `1` |
| `scenario` | Scenario ID |
| `unsupported` | Scenario ID, reason |
| `frame` | Unique frame ID, input stamp, submission stamp, actual presentation stamp |

The header is followed by one `scenario` or `unsupported` row. A supported capture may contain zero or more frame rows. An unsupported capture ends after its reason. Each stamp has three columns for a signed 64-bit nanosecond timestamp, measurement source ID and clock domain ID. Use `-` in all three columns when a stage is unavailable. Frame rows retain capture order.

Identify the producer of each timestamp, for example `motion-event`, `renderer-submit` or `compositor-present`. Use a shared clock domain ID only when stamps have the same time base and origin. Timestamps within a frame must advance or stay equal across stages that share a domain. A presentation stamp requires a measurement of actual display presentation from the platform. Keep it unavailable when the platform only reports submission or an estimate.

From the Bmaps root, run the focused replay and capture tests.

```sh
JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew -p mir :mir-test-support:test --tests '*Replay*' --offline --console=plain
```
