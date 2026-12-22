# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from subprocess import CompletedProcess
import unittest
from unittest.mock import call, patch

from ci import kdoc_maven


def result(message="", code=1):
    return CompletedProcess(["mvn"], code, stdout=message)


class KDocMavenTest(unittest.TestCase):
    def resolve(self, *responses):
        with patch.object(kdoc_maven.subprocess, "run", side_effect=responses) as run, \
                patch.object(kdoc_maven.time, "sleep") as sleep, redirect_stdout(StringIO()):
            status = kdoc_maven.resolve()
        return status, run.call_args_list, sleep.call_args_list

    def test_rate_limit_then_timeout_then_success(self):
        status, attempts, delays = self.resolve(
            result("Could not transfer artifact from/to central: HTTP Status: 429"),
            result("Read timed out"), result(code=0))
        self.assertEqual(0, status)
        self.assertEqual([call(15), call(30)], delays)
        self.assertEqual(3, len(attempts))
        self.assertIn("-U", attempts[1].args[0])
        self.assertIn("-Dmdep.outputFile=classpath.txt", attempts[2].args[0])

    def test_persistent_server_error_still_fails(self):
        status, attempts, delays = self.resolve(*[result("status code: 503", 7)] * 3)
        self.assertEqual(7, status)
        self.assertEqual(3, len(attempts))
        self.assertEqual(2, len(delays))

    def test_no_retry_for_missing_artifact_or_invalid_pom(self):
        for message in ("HTTP Status: 404", "Invalid POM at line 429", "HTTP Status: 401"):
            with self.subTest(message=message):
                status, attempts, delays = self.resolve(result(message))
                self.assertEqual(1, status)
                self.assertEqual(1, len(attempts))
                self.assertEqual([], delays)

    def test_quality_job_caches_maven_and_checks_the_resolved_classpath(self):
        workflow = (Path(__file__).resolve().parents[2] / ".github/workflows/ci.yml").read_text()
        quality = workflow.split("  host:")[0]
        self.assertIn("~/.m2/repository", quality)
        self.assertIn("hashFiles('mir/gradle/libs.versions.toml', 'scripts/ci/kdoc_maven.py')", quality)
        self.assertIn("scripts/ci/kdoc_maven.py", quality.split("cd \"$RUNNER_TEMP\"")[1])
        self.assertIn("test -s classpath.txt", quality)
