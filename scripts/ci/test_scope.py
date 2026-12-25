# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import json
from pathlib import Path
import subprocess
import sys
import textwrap
import unittest

from . import scope


WORKFLOW = (Path(__file__).resolve().parents[2] / ".github/workflows/ci.yml").read_text()


class ScopeTest(unittest.TestCase):
    def test_only_documentation_and_showcase_media(self):
        paths = ["README.md", "AGENTS.md", "CODE_STYLE.md", "CONTRIBUTING.md", "mir/GUIDE.md",
                 "benchmarks/mir/README.md", "docs/plans/Some notes.md", "docs/media/mir/gallery.mp4",
                 "docs/media/mir/photo.jpg", "docs/media/mir/pulse.gif"]
        self.assertTrue(scope.docs_only(paths))

    def test_unknown_mixed_and_renamed_inputs_keep_code_checks(self):
        self.assertFalse(scope.docs_only([]))
        for path in ["build.gradle.kts", ".github/workflows/ci.yml", "scripts/ci/scope.py",
                     "mir/src/test/README.md", "THIRD-PARTY-NOTICES.md", "mir/COMMERCIAL-LICENSE.md",
                     "docs/media/mir/script.py", "docs/tool.sh", "app/src/main/icon.jpg",
                     "docs/file.md\napp.kt"]:
            with self.subTest(path=path):
                self.assertFalse(scope.docs_only(["README.md", path]))

    def test_aggregate_requires_expected_jobs_and_valid_scope(self):
        script = textwrap.dedent(WORKFLOW.split('python3 - <<\'PY\' >> "$GITHUB_STEP_SUMMARY"\n')[1].split('\n          PY')[0])
        for docs, full, required in [
            ("true", "true", {"scope", "quality"}),
            ("true", "false", {"scope", "quality"}),
            ("false", "false", {"scope", "quality", "host", "native"}),
            ("false", "true", {"scope", "quality", "host", "native", "android", "ios", "distribution"}),
        ]:
            jobs = {name: {"result": "success" if name in required else "skipped"}
                    for name in ("scope", "quality", "host", "native", "android", "ios", "distribution")}
            jobs["scope"]["outputs"] = {"docs_only": docs}

            def passes(results):
                run = subprocess.run([sys.executable, "-c", script], capture_output=True,
                                     env={"JOBS": json.dumps(results), "FULL": full})
                self.assertEqual(run.stderr, b"")
                return run.returncode == 0

            with self.subTest(docs=docs, full=full):
                self.assertTrue(passes(jobs))
                for name in required:
                    self.assertFalse(passes({**jobs, name: {**jobs[name], "result": "skipped"}}))
                self.assertFalse(passes({**jobs, "android": {"result": "cancelled"}}))
                self.assertFalse(passes({**jobs, "host": {"result": "failure"}}))
                self.assertFalse(passes({**jobs, "scope": {"result": "success", "outputs": {}}}))
