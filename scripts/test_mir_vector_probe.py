# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from mir_vector_probe import compact, profile


class VectorProbeTest(unittest.TestCase):
    def test_compact_preserves_path_kind_and_coordinates(self):
        paths = [1, 2, 2, -.25, 1, 1, 0, 0, 3, 3, 0, 0, 1, 0, 0, 1]
        self.assertEqual(list(compact(paths)), [2, 2, -.25, 1, 1, 0, -1, 3, 0, 0, 1, 0, 0, 1])
        with self.assertRaises(ValueError):
            compact(paths[:-1])

    def test_probe_counts_fallback_and_excludes_warmup(self):
        observations = []
        def request(scale, x, y):
            observations.append((scale, x, y))
            return (1, 128 if x == 0 else 0)

        report = profile(request, (1, 2))
        self.assertEqual(10, len(observations))
        self.assertEqual(5, report["requests"])
        self.assertEqual(5, report["cpu"])
        self.assertEqual(3, report["indexed"])
        self.assertEqual(384, report["packed_bytes"])
        self.assertEqual(2, report["fallback"])
