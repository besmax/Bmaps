/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.replay;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class FrameCaptureReplayTest {
    private static final String HEADER = "MIR-CAPTURE\t1\n";
    private static final String SCENARIO = HEADER + "scenario\tm02-dense\n";

    @Test
    public void roundTripsIndependentMeasuredStagesAndUnavailableFields() {
        String wire = SCENARIO
                + "frame\tf1\t40\tmotion-event\tboot\t60\trenderer\tboot\t20\tcompositor\tdisplay\n"
                + "frame\tf2\t-\t-\t-\t70\trenderer\tboot\t-\t-\t-\n"
                + "frame\tf3\t-\t-\t-\t-\t-\t-\t-\t-\t-\n";
        var capture = FrameCapture.parse(wire);
        assertEquals("m02-dense", capture.scenario());
        assertNull(capture.unsupportedReason());
        assertEquals(List.of(
                new FrameCapture.Frame("f1", new FrameCapture.Stamp(40, "motion-event", "boot"),
                        new FrameCapture.Stamp(60, "renderer", "boot"),
                        new FrameCapture.Stamp(20, "compositor", "display")),
                new FrameCapture.Frame("f2", null, new FrameCapture.Stamp(70, "renderer", "boot"), null),
                new FrameCapture.Frame("f3", null, null, null)), capture.frames());
        assertEquals(wire, capture.encode());
        assertEquals(capture, FrameCapture.parse(capture.encode()));
    }

    @Test
    public void preservesAnExplicitUnsupportedScenario() {
        String wire = HEADER + "unsupported\tapi29\tNo supported baseline host\n";
        var capture = FrameCapture.parse(wire);
        assertEquals("api29", capture.scenario());
        assertEquals("No supported baseline host", capture.unsupportedReason());
        assertTrue(capture.frames().isEmpty());
        assertEquals(wire, capture.encode());
    }

    @Test
    public void rejectsIncompleteStampsAndBackwardTimesOnlyWithinAClockDomain() {
        String frame = "frame\tf1\t40\tinput\tboot\t-\t-\t-\t60\tcompositor\tboot\n";
        for (String wire : List.of(
                SCENARIO.replace("\t1\n", "\t2\n"),
                SCENARIO + frame + frame,
                SCENARIO + frame.replace("\t40\tinput", "\t-\tinput"),
                SCENARIO + frame.replace("\t60\tcompositor", "\t39\tcompositor"),
                SCENARIO + frame.replace("\t-\t-\t-\t60", "\t61\tsubmit\tboot\t60"),
                SCENARIO + frame.replace("\t40\tinput", "\t9223372036854775808\tinput"),
                HEADER + "unsupported\tid\tNo presentation callback\n" + frame)) {
            assertThrows(wire, IllegalArgumentException.class, () -> FrameCapture.parse(wire));
        }
        var capture = FrameCapture.parse(SCENARIO + frame.replace("\t60\tcompositor\tboot",
                "\t39\tcompositor\tdisplay"));
        assertEquals(39, capture.frames().getFirst().presentation().timeNs());
    }
}
