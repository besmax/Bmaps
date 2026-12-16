# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from trace_motion import join_motion


class MotionTraceTest(unittest.TestCase):
    def setUp(self):
        self.frame = dict(gpu=dict(revision=3), compose=dict(revision=2), revision_delta=-1,
                          marker_offset_px=dict(distance=16.5))
        self.line = "owner=1 motion=Pan revision=3 inputNs=100 submitReturnNs=105 x=4 y=7 eglId=8"
        self.present = "owner=1 eglId=8 inputNs=100 presentNs=130 latencyNs=30 source=EGL_DISPLAY_PRESENT_TIME_ANDROID"

    def test_exact_owner_frame_and_clock(self):
        trace = join_motion(self.frame, [self.line, self.present])
        self.assertEqual((100, 105, 130), trace)
        for key in ("owner=1", "eglId=8", "inputNs=100", "source=EGL_DISPLAY_PRESENT_TIME_ANDROID"):
            self.assertEqual((100, 105, None), join_motion(self.frame, [self.line, self.present.replace(key, key+"0")]))
        self.assertEqual((100, 105, None), join_motion(self.frame, [self.line, self.present.replace("130", "90")]))

    def test_ambiguous_or_unobserved(self):
        for lines in ([], [self.line, self.line], [self.line.replace("revision=3", "revision=4")]):
            self.assertEqual((None, None, None), join_motion(self.frame, lines))
        self.assertEqual((100, 105, None), join_motion(self.frame, [self.line, self.present, self.present]))
        self.assertEqual((None, None, None), join_motion(dict(gpu=dict(revision=None)), [self.line]))

    def test_physical_metal_and_simulator(self):
        line = "M27 Metal generation=1 revision=3 presentsWithTransaction=1 inputNanos=105 presentedTimeNanos=131 latencyNanos=26 x=1 y=2"
        self.assertEqual((105, None, 131), join_motion(self.frame, [line]))
        self.assertEqual((None, None, None), join_motion(self.frame, ["M27 Metal revision=3 acquired=3"]))
        self.assertEqual((None, None, None), join_motion(self.frame, [line.replace("latencyNanos=26", "replay=1")]))

    def test_native_generation_and_revision_must_match(self):
        submitted = self.line + " generation=9 backend=Gles"
        confirmation = self.present + " generation=9 confirmedRevision=3"
        self.assertEqual((100, 105, 130), join_motion(self.frame, [submitted, confirmation]))
        for wrong in (self.present, confirmation.replace("generation=9", "generation=8"),
                      confirmation.replace("Revision=3", "Revision=2"), confirmation.replace("latencyNs=30", "latencyNs=31")):
            self.assertEqual((100, 105, None), join_motion(self.frame, [submitted, wrong]))
        for backend in ("Vulkan", "Metal"):
            self.assertEqual((100, 105, None), join_motion(self.frame, [submitted.replace("Gles", backend), confirmation]))

    def test_bad_latency_cannot_confirm_zero_delay(self):
        submitted = self.line + " generation=9 backend=Gles"
        malformed = self.present.replace("presentNs=130", "presentNs=100").replace("latencyNs=30", "latencyNs=unknown")
        confirmation = malformed + " generation=9 confirmedRevision=3"
        self.assertEqual((100, 105, None), join_motion(self.frame, [submitted, confirmation]))
