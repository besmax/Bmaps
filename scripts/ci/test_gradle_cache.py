# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]


class GradleCacheTest(unittest.TestCase):
    def test_all_gradle_jobs_use_enhanced_cache_with_read_only_forks(self):
        workflow = (ROOT / ".github/workflows/ci.yml").read_text()
        setup = workflow.split("- &gradle\n", 1)[1].split("- &android-sdk", 1)[0]
        self.assertIn("cache-provider: enhanced", setup)
        self.assertIn("cache-read-only: ${{ github.event.pull_request.head.repo.fork == true }}", setup)
        self.assertEqual(workflow.count("- *gradle\n"), 4)

    def test_distribution_measures_all_three_isolated_builds(self):
        script = (ROOT / "scripts/ci/mir_distribution.sh").read_text()
        for project in ("mir", "consumer", "host"):
            self.assertIn(f"run_gradle {project} ", script)
        self.assertIn("GITHUB_STEP_SUMMARY", script)
