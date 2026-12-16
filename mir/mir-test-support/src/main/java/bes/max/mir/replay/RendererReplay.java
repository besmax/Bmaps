/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.replay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;

public record RendererReplay(String scenario, CacheState cache, String unsupportedReason,
                             List<String> seeds, List<Step> steps) {
    private static final String MAGIC = "MIR-REPLAY";
    private static final String VERSION = "1";
    private static final Comparator<Step> ORDER = Comparator.comparingLong(Step::atNs)
            .thenComparingLong(Step::order);

    public RendererReplay {
        ReplayWire.token(scenario);
        seeds = List.copyOf(seeds);
        steps = steps.stream().sorted(ORDER).toList();
        if (unsupportedReason != null) {
            ReplayWire.text(unsupportedReason);
            if (cache != null || !seeds.isEmpty() || !steps.isEmpty()) {
                throw new IllegalArgumentException("Unsupported replay cannot specify a cache or events");
            }
        } else {
            Objects.requireNonNull(cache, "cache");
            if (cache == CacheState.WARM ? seeds.isEmpty() : !seeds.isEmpty()) {
                throw new IllegalArgumentException("Warm replay requires seeds and cold replay starts empty");
            }
            seeds.forEach(RendererReplay::validateAsset);
            if (new HashSet<>(seeds).size() != seeds.size()) {
                throw new IllegalArgumentException("Duplicate cache seed");
            }
            validateSteps(steps);
        }
    }

    private static void validateSteps(List<Step> steps) {
        var requests = new HashSet<String>();
        var pending = new HashSet<String>();
        var checkpoints = new HashSet<String>();
        Step previous = null;
        for (Step step : steps) {
            if (previous != null && ORDER.compare(previous, step) == 0) {
                throw new IllegalArgumentException("Duplicate time and order: " + step.atNs + ", " + step.order);
            }
            switch (step.event) {
                case TileRequest request -> {
                    if (!requests.add(request.id)) {
                        throw new IllegalArgumentException("Duplicate tile request: " + request.id);
                    }
                    pending.add(request.id);
                }
                case TileCompletion completion -> {
                    if (!pending.remove(completion.id)) {
                        throw new IllegalArgumentException("Completion without pending request: " + completion.id);
                    }
                }
                case Checkpoint checkpoint -> {
                    if (!checkpoints.add(checkpoint.id)) {
                        throw new IllegalArgumentException("Duplicate checkpoint: " + checkpoint.id);
                    }
                }
                default -> { }
            }
            previous = step;
        }
        if (!pending.isEmpty()) {
            throw new IllegalArgumentException("Requests without completion: " + pending);
        }
    }

    public static RendererReplay parse(String wire) {
        var rows = ReplayWire.rows(wire, MAGIC, VERSION);
        var scenario = rows.getFirst().require(3);
        if (scenario.tag().equals("unsupported") && rows.size() == 1) {
            return new RendererReplay(scenario.field(1), null, scenario.field(2), List.of(), List.of());
        }
        if (!scenario.tag().equals("scenario")) {
            throw new IllegalArgumentException("Expected a scenario or standalone unsupported row");
        }
        var seeds = new ArrayList<String>();
        var steps = new ArrayList<Step>();
        for (int i = 1; i < rows.size(); i++) {
            var row = rows.get(i);
            if (row.tag().equals("seed") && steps.isEmpty()) {
                seeds.add(row.require(2).field(1));
            } else {
                steps.add(parseStep(row));
            }
        }
        CacheState cache = switch (scenario.field(2)) {
            case "cold" -> CacheState.COLD;
            case "warm" -> CacheState.WARM;
            default -> throw new IllegalArgumentException("Unknown cache state: " + scenario.field(2));
        };
        return new RendererReplay(scenario.field(1), cache, null, seeds, steps);
    }

    private static Step parseStep(ReplayWire.Row row) {
        row.requireTag("at");
        Event event = switch (row.field(3)) {
            case "set" -> {
                row.require(8);
                yield new SetCamera(row.decimal(4), row.decimal(5), row.decimal(6), row.decimal(7));
            }
            case "pan" -> {
                row.require(6);
                yield new Pan(row.decimal(4), row.decimal(5));
            }
            case "pinch" -> {
                row.require(7);
                yield new Pinch(row.decimal(4), row.decimal(5), row.decimal(6));
            }
            case "rotate" -> {
                row.require(7);
                yield new Rotate(row.decimal(4), row.decimal(5), row.decimal(6));
            }
            case "request" -> {
                row.require(6);
                yield new TileRequest(row.field(4), row.field(5));
            }
            case "complete" -> {
                row.require(6);
                TileOutcome outcome = switch (row.field(5)) {
                    case "ready" -> TileOutcome.READY;
                    case "missing" -> TileOutcome.MISSING;
                    case "corrupt" -> TileOutcome.CORRUPT;
                    default -> throw new IllegalArgumentException("Unknown tile outcome: " + row.field(5));
                };
                yield new TileCompletion(row.field(4), outcome);
            }
            case "checkpoint" -> {
                row.require(6);
                yield new Checkpoint(row.field(4), row.field(5));
            }
            default -> throw new IllegalArgumentException("Unknown replay event: " + row.field(3));
        };
        return new Step(row.integer(1), row.integer(2), event);
    }

    public String encode() {
        var wire = new StringBuilder();
        ReplayWire.append(wire, MAGIC, VERSION);
        if (unsupportedReason != null) {
            ReplayWire.append(wire, "unsupported", scenario, unsupportedReason);
            return wire.toString();
        }

        ReplayWire.append(wire, "scenario", scenario, cache.name().toLowerCase(Locale.ROOT));
        for (String seed : seeds) {
            ReplayWire.append(wire, "seed", seed);
        }
        for (Step step : steps) {
            wire.append("at\t").append(step.atNs).append('\t').append(step.order).append('\t');
            switch (step.event) {
                case SetCamera camera -> ReplayWire.append(wire, "set",
                        camera.centerX, camera.centerY, camera.pixelsPerUnit, camera.clockwiseDegrees);
                case Pan pan -> ReplayWire.append(wire, "pan", pan.dxPx, pan.dyPx);
                case Pinch pinch -> ReplayWire.append(wire, "pinch", pinch.anchorXPx, pinch.anchorYPx, pinch.scale);
                case Rotate rotate -> ReplayWire.append(wire, "rotate",
                        rotate.anchorXPx, rotate.anchorYPx, rotate.clockwiseDegrees);
                case TileRequest request -> ReplayWire.append(wire, "request", request.id, request.asset);
                case TileCompletion completion -> ReplayWire.append(wire, "complete", completion.id,
                        completion.outcome.name().toLowerCase(Locale.ROOT));
                case Checkpoint checkpoint -> ReplayWire.append(wire, "checkpoint",
                        checkpoint.id, checkpoint.expected);
            }
        }
        return wire.toString();
    }

    /** Returns false for an unsupported scenario. A supported run invokes the target synchronously. */
    public boolean play(Target target) {
        if (unsupportedReason != null) {
            return false;
        }
        var clock = new VirtualClock();
        target.start(cache, seeds, clock);
        for (Step step : steps) {
            clock.atNs = step.atNs;
            if (step.event instanceof Checkpoint checkpoint) {
                String actual = target.checkpoint(checkpoint.id);
                if (!checkpoint.expected.equals(actual)) {
                    throw new IllegalStateException("Checkpoint %s at %d ns expected [%s], got [%s]"
                            .formatted(checkpoint.id, step.atNs, checkpoint.expected, actual));
                }
            } else {
                target.apply(step.event);
            }
        }
        return true;
    }

    private static void validateAsset(String path) {
        for (String segment : path.split("/", -1)) {
            ReplayWire.token(segment);
        }
    }

    private static void checkFinite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Camera values must be finite");
            }
        }
    }

    private static void checkPositive(double value) {
        checkFinite(value);
        if (value <= 0) {
            throw new IllegalArgumentException("Camera scale must be positive");
        }
    }

    private static final class VirtualClock implements LongSupplier {
        private long atNs;

        @Override
        public long getAsLong() {
            return atNs;
        }
    }

    public enum CacheState { COLD, WARM }

    public enum TileOutcome { READY, MISSING, CORRUPT }

    public record Step(long atNs, long order, Event event) {
        public Step {
            if (atNs < 0 || order < 0) {
                throw new IllegalArgumentException("Replay time and order must be nonnegative");
            }
            Objects.requireNonNull(event, "event");
        }
    }

    public sealed interface Event permits SetCamera, Pan, Pinch, Rotate, TileRequest, TileCompletion, Checkpoint {}

    public record SetCamera(double centerX, double centerY, double pixelsPerUnit, double clockwiseDegrees)
            implements Event {
        public SetCamera {
            checkFinite(centerX, centerY, clockwiseDegrees);
            checkPositive(pixelsPerUnit);
        }
    }

    public record Pan(double dxPx, double dyPx) implements Event {
        public Pan {
            checkFinite(dxPx, dyPx);
        }
    }

    public record Pinch(double anchorXPx, double anchorYPx, double scale) implements Event {
        public Pinch {
            checkFinite(anchorXPx, anchorYPx);
            checkPositive(scale);
        }
    }

    public record Rotate(double anchorXPx, double anchorYPx, double clockwiseDegrees) implements Event {
        public Rotate {
            checkFinite(anchorXPx, anchorYPx, clockwiseDegrees);
        }
    }

    public record TileRequest(String id, String asset) implements Event {
        public TileRequest {
            ReplayWire.token(id);
            validateAsset(asset);
        }
    }

    public record TileCompletion(String id, TileOutcome outcome) implements Event {
        public TileCompletion {
            ReplayWire.token(id);
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    public record Checkpoint(String id, String expected) implements Event {
        public Checkpoint {
            ReplayWire.token(id);
            ReplayWire.text(expected);
        }
    }

    public interface Target {
        void start(CacheState cache, List<String> seeds, LongSupplier clock);

        void apply(Event event);

        String checkpoint(String id);
    }
}
