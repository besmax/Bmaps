# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


class MirConsumerMemoryTest(unittest.TestCase):
    def test_isolated_native_link_has_its_own_gradle_memory_budget(self):
        consumer = Path(__file__).resolve().parents[1] / "mir/verification/publication-consumer"
        properties = (consumer / "gradle.properties").read_text().splitlines()
        args = [line.split("=", 1)[1] for line in properties if line.startswith("org.gradle.jvmargs=")]
        self.assertEqual(1, len(args))
        self.assertIn("-Xmx3072m", args[0].split())
        self.assertIn("-XX:MaxMetaspaceSize=1024m", args[0].split())
