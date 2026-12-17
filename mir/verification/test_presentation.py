# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


import unittest

from presentation import summarize, merge_polls, compare


class PresentationTest(unittest.TestCase):
    def test_skip_pending_stale_and_repeated_frames(self):
        poll = "10000000\n0 0 0\n1 10 1\n3 10000000 2\n4 20000000 3\n5 9223372036854775807 4"
        other = "10000000\n4 20000000 3\n6 50000000 4\n7 60000000 5"
        period, frames = merge_polls([poll, other], start=10000000, end=55000000)
        self.assertEqual(frames, [10000000, 20000000, 50000000])
        metrics = summarize(period, frames)
        self.assertEqual(metrics["p50_ms"], 10)
        self.assertEqual(metrics["p99_ms"], 30)
        self.assertEqual(metrics["missed_percent"], 50)
        self.assertIsNone(metrics["input_ms"])

    def test_incomplete_or_discontinuous_traces_cannot_pass(self):
        for polls in [["10\n1 2 3", "11\n1 2 3"], ["10\n1 4 2\n2 3 2"],
                      ["10\n1 2 3", "10\n1 4 2"], ["10\n1 2"], ["0\n1 2 3"]]:
            with self.assertRaises(ValueError):
                merge_polls(polls, 0, 100)
        with self.assertRaises(ValueError):
            summarize(10, [2])

    def test_workload_mismatch_is_not_a_speedup(self):
        run = dict(preset="mixed", seed=41, count=100000, emitted=160, cache="warm",
                   width=800, height=800, hz=60, replay="v1", source="earth", represented=1000)
        self.assertTrue(compare(run, dict(run, renderer="mir")))
        for key in run:
            self.assertFalse(compare(run, dict(run, **{key: None})))
        self.assertFalse(compare({}, {}))
