/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.replay;

import java.util.HashSet;
import java.util.List;

public record FrameCapture(String scenario, String unsupportedReason, List<Frame> frames) {
    private static final String MAGIC = "MIR-CAPTURE";
    private static final String VERSION = "1";
    private static final String UNAVAILABLE = "-";

    public FrameCapture {
        ReplayWire.token(scenario);
        frames = List.copyOf(frames);
        if (unsupportedReason != null) {
            ReplayWire.text(unsupportedReason);
            if (!frames.isEmpty()) {
                throw new IllegalArgumentException("Unsupported capture cannot contain frames");
            }
        }
        var ids = new HashSet<String>();
        for (Frame frame : frames) {
            if (!ids.add(frame.id)) {
                throw new IllegalArgumentException("Duplicate frame: " + frame.id);
            }
        }
    }

    public static FrameCapture parse(String wire) {
        var rows = ReplayWire.rows(wire, MAGIC, VERSION);
        var scenario = rows.getFirst();
        if (scenario.tag().equals("unsupported") && rows.size() == 1) {
            scenario.require(3);
            return new FrameCapture(scenario.field(1), scenario.field(2), List.of());
        }
        scenario.requireTag("scenario").require(2);
        return new FrameCapture(scenario.field(1), null,
                rows.stream().skip(1).map(FrameCapture::parseFrame).toList());
    }

    private static Frame parseFrame(ReplayWire.Row row) {
        row.requireTag("frame").require(11);
        return new Frame(row.field(1), parseStamp(row, 2), parseStamp(row, 5), parseStamp(row, 8));
    }

    private static Stamp parseStamp(ReplayWire.Row row, int offset) {
        if (row.field(offset).equals(UNAVAILABLE) && row.field(offset + 1).equals(UNAVAILABLE)
                && row.field(offset + 2).equals(UNAVAILABLE)) {
            return null;
        }
        return new Stamp(row.integer(offset), row.field(offset + 1), row.field(offset + 2));
    }

    public String encode() {
        var wire = new StringBuilder();
        ReplayWire.append(wire, MAGIC, VERSION);
        if (unsupportedReason != null) {
            ReplayWire.append(wire, "unsupported", scenario, unsupportedReason);
            return wire.toString();
        }

        ReplayWire.append(wire, "scenario", scenario);
        for (Frame frame : frames) {
            wire.append("frame\t").append(frame.id);
            appendStamp(wire, frame.input);
            appendStamp(wire, frame.submission);
            appendStamp(wire, frame.presentation);
            wire.append('\n');
        }
        return wire.toString();
    }

    private static void appendStamp(StringBuilder wire, Stamp stamp) {
        if (stamp == null) {
            wire.append("\t-\t-\t-");
        } else {
            wire.append('\t').append(stamp.timeNs)
                    .append('\t').append(stamp.source).append('\t').append(stamp.clockDomain);
        }
    }

    private static void requireOrder(Stamp earlier, Stamp later) {
        if (earlier != null && later != null && earlier.clockDomain.equals(later.clockDomain)
                && earlier.timeNs > later.timeNs) {
            throw new IllegalArgumentException("Frame timestamps go backward in clock domain " + earlier.clockDomain);
        }
    }

    public record Stamp(long timeNs, String source, String clockDomain) {
        public Stamp {
            ReplayWire.token(source);
            ReplayWire.token(clockDomain);
        }
    }

    public record Frame(String id, Stamp input, Stamp submission, Stamp presentation) {
        public Frame {
            ReplayWire.token(id);
            requireOrder(input, submission);
            requireOrder(input, presentation);
            requireOrder(submission, presentation);
        }
    }
}
