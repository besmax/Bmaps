/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.replay;

import bes.max.mir.fixtures.RasterFixtureExporter;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import static bes.max.mir.replay.RendererReplay.*;
import static org.junit.Assert.*;

public class RendererReplayTest {
    private static final String HEADER = "MIR-REPLAY\t1\n";
    private static final String GRID = "dense/grid/1/0/0.png";

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void playsThePackagedM02SampleAgainstExportedTiles() throws IOException {
        var output = temporaryFolder.newFolder().toPath();
        RasterFixtureExporter.export(output);
        String wire;
        try (var sample = getClass().getResourceAsStream("m02-dense.tsv")) {
            assertNotNull(sample);
            wire = new String(sample.readAllBytes(), StandardCharsets.UTF_8);
        }

        var replay = RendererReplay.parse(wire);
        var target = new FixtureTarget(output);
        assertEquals("m02-dense", replay.scenario());
        assertTrue(replay.play(target));
        assertEquals(List.of(
                "0:COLD:[]", "0:SetCamera", "0:TileRequest",
                "4:Pan", "4:before", "8:Pinch", "8:Rotate", "8:TileCompletion",
                "9:TileRequest", "9:TileRequest",
                "12:TileCompletion", "14:TileCompletion", "14:after"), target.events);
        assertEquals(List.of(GRID), target.ready);
        assertEquals(6, target.xPx, 0);
        assertEquals(-2, target.yPx, 0);
        assertEquals(512, target.pixelsPerUnit, 0);
        assertEquals(15, target.degrees, 0);
        assertTrue(replay.play(new FixtureTarget(output)));
        assertEquals(replay, RendererReplay.parse(replay.encode()));
    }

    @Test
    public void primesAWarmRunAndSortsEachTimestampByExplicitOrder() throws IOException {
        var output = temporaryFolder.newFolder().toPath();
        RasterFixtureExporter.export(output);
        var replay = RendererReplay.parse(HEADER
                + "scenario\twarm-grid\twarm\n"
                + "seed\t" + GRID + "\n"
                + "at\t10\t2\tcheckpoint\tready\t0.0,0.0,256.0,0.0|1,0,0,0\n"
                + "at\t0\t5\tset\t0\t0\t256\t0\n"
                + "at\t10\t1\tpan\t0\t0\n");
        var target = new FixtureTarget(output);
        assertTrue(replay.play(target));
        assertEquals(List.of("0:WARM:[" + GRID + "]", "0:SetCamera", "10:Pan", "10:ready"),
                target.events);
        assertEquals(List.of(GRID), target.ready);
        assertTrue(replay.encode().indexOf("\tpan\t") < replay.encode().indexOf("\tcheckpoint\t"));
    }

    @Test
    public void distinguishesUnsupportedAndReportsCheckpointMismatches() {
        var unsupported = RendererReplay.parse(HEADER + "unsupported\tapi29\tHost API unavailable\n");
        assertEquals("api29", unsupported.scenario());
        assertEquals("Host API unavailable", unsupported.unsupportedReason());
        var target = new FixtureTarget(null);
        assertFalse(unsupported.play(target));
        assertTrue(target.events.isEmpty());
        assertEquals(unsupported, RendererReplay.parse(unsupported.encode()));

        var replay = RendererReplay.parse(HEADER + "scenario\tbad-checkpoint\tcold\n"
                + "at\t3\t0\tcheckpoint\twrong\texpected-state\n");
        var mismatch = assertThrows(IllegalStateException.class, () -> replay.play(target));
        assertTrue(mismatch.getMessage().contains("wrong"));
        assertTrue(mismatch.getMessage().contains("expected-state"));
        assertEquals(List.of("0:COLD:[]", "3:wrong"), target.events);
    }

    @Test
    public void rejectsMalformedEventsAndInvalidTileLifetimes() {
        String start = HEADER + "scenario\ttile-test\tcold\n";
        String request = "at\t6\t1\trequest\ta\t" + GRID + "\n";
        String completion = "at\t6\t2\tcomplete\ta\tready\n";
        for (String wire : List.of(
                start.replace("\t1\n", "\t2\n"),
                start + "seed\t" + GRID + "\n",
                start.replace("\tcold", "\twarm"),
                start + "at\t-1\t0\tpan\t1\t2\n",
                start + "at\t0\t0\tpan\tNaN\t2\n",
                start + "at\t0\t0\tpinch\t1\t2\t0\n",
                start + "at\t0\t0\trotate\t1\t2\n",
                start + "at\t0\t0\tpan\t1\t2\n" + "at\t0\t0\tpan\t2\t3\n",
                start + completion,
                start + request,
                start + request + completion + completion.replace("\t2\t", "\t3\t"),
                start + request + completion.replace("\t6\t", "\t5\t"),
                start + request.replace(GRID, "../grid.png") + completion,
                start + request + completion.replace("ready", "unknown"),
                HEADER + "unsupported\tid\tNo presentation callback\n" + request)) {
            assertThrows(wire, IllegalArgumentException.class, () -> RendererReplay.parse(wire));
        }
    }

    private static final class FixtureTarget implements Target {
        private final Path fixture;
        private final List<String> events = new ArrayList<>();
        private final List<String> ready = new ArrayList<>();
        private final Map<String, String> pending = new LinkedHashMap<>();
        private LongSupplier clock;
        private double xPx;
        private double yPx;
        private double pixelsPerUnit;
        private double degrees;
        private int missing;
        private int corrupt;

        private FixtureTarget(Path fixture) {
            this.fixture = fixture;
        }

        @Override
        public void start(CacheState cache, List<String> seeds, LongSupplier clock) {
            this.clock = clock;
            mark(cache + ":" + seeds);
            seeds.forEach(this::load);
        }

        @Override
        public void apply(Event event) {
            mark(event.getClass().getSimpleName());
            switch (event) {
                case SetCamera camera -> {
                    pixelsPerUnit = camera.pixelsPerUnit();
                    xPx = camera.centerX() * pixelsPerUnit;
                    yPx = camera.centerY() * pixelsPerUnit;
                    degrees = camera.clockwiseDegrees();
                }
                case Pan pan -> {
                    xPx += pan.dxPx();
                    yPx += pan.dyPx();
                }
                case Pinch pinch -> {
                    xPx = pinch.anchorXPx() + (xPx - pinch.anchorXPx()) * pinch.scale();
                    yPx = pinch.anchorYPx() + (yPx - pinch.anchorYPx()) * pinch.scale();
                    pixelsPerUnit *= pinch.scale();
                }
                case Rotate rotate -> {
                    assertEquals(6, rotate.anchorXPx(), 0);
                    assertEquals(-2, rotate.anchorYPx(), 0);
                    degrees += rotate.clockwiseDegrees();
                }
                case TileRequest request -> pending.put(request.id(), request.asset());
                case TileCompletion completion -> {
                    String asset = pending.remove(completion.id());
                    assertNotNull(asset);
                    switch (completion.outcome()) {
                        case READY -> load(asset);
                        case MISSING -> {
                            assertFalse(Files.exists(fixture.resolve(asset)));
                            missing++;
                        }
                        case CORRUPT -> {
                            assertTrue(Files.isRegularFile(fixture.resolve(asset)));
                            corrupt++;
                        }
                    }
                }
                default -> throw new AssertionError(event);
            }
        }

        @Override
        public String checkpoint(String id) {
            mark(id);
            return xPx + "," + yPx + "," + pixelsPerUnit + "," + degrees + "|"
                    + ready.size() + "," + missing + "," + corrupt + "," + pending.size();
        }

        private void load(String asset) {
            try {
                assertTrue(Files.size(fixture.resolve(asset)) > 0);
                ready.add(asset);
            } catch (IOException error) {
                throw new AssertionError(error);
            }
        }

        private void mark(String event) {
            events.add(clock.getAsLong() + ":" + event);
        }
    }
}
