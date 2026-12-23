# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from ci.gesture_replay import verify


class GestureReplayTest(unittest.TestCase):
    def test_requires_matching_start_distinct_endings_and_profile_parity(self):
        good = {"fling": [("a", "b")] * 4, "stationaryRelease": [("a", "c")] * 4}
        verify(good)
        for last in [("a", "x"), ("x", "b"), ("a", "a")]:
            with self.subTest(last=last), self.assertRaises(ValueError):
                verify(dict(good, fling=[("a", "b")] * 3 + [last]))
        with self.assertRaises(ValueError):
            verify(dict(good, fling=good["stationaryRelease"]))
        with self.assertRaises(ValueError):
            verify(dict(good, fling=[("a", "b")] * 3))
        with self.assertRaises(ValueError):
            verify(dict(good, fling=[("x", "b")] * 4))
