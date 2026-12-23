# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


import unittest

from check_android_recovery import visible, submitted


class RecoveryTest(unittest.TestCase):
    def test_suspended_host_must_not_submit(self):
        log = 'Mir handoff submitted 0\nMir handoff switch 1\nMir handoff submitted 1'
        self.assertTrue(submitted(log, 1))
        self.assertFalse(submitted(log, 3))
        with self.assertRaises(AssertionError):
            submitted(log + '\nMir handoff submitted 0', 1)

    def test_stale_frames_fail_both_directions(self):
        grid = bytes.fromhex('186c86') * 60000 + bytes.fromhex('ffb042') * 501
        second = grid + bytes.fromhex('b82266') * 60000
        self.assertTrue(visible(grid, 0))
        self.assertFalse(visible(grid, 1))
        self.assertTrue(visible(second, 1))
        self.assertFalse(visible(second, 0))
        self.assertFalse(visible(grid + bytes.fromhex('b82266') * 50, 0))

    def test_hidden_submission_before_next_switch(self):
        log = 'Mir handoff submitted 0\nMir handoff submitted 1\nMir handoff switch 1\nMir handoff submitted 1'
        with self.assertRaises(AssertionError):
            submitted(log, 1)

    def test_unaligned_bytes_are_not_pixels(self):
        grid = bytes.fromhex('186c86') * 60000 + bytes.fromhex('ffb042') * 501
        self.assertFalse(visible(b'x' + grid + b'xx', 0))
