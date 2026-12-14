# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import tempfile
import unittest

from ci.results import summarize


class TestReports(unittest.TestCase):
    def setUp(self):
        workspace = tempfile.TemporaryDirectory()
        self.addCleanup(workspace.cleanup)
        self.root = Path(workspace.name)

    def report(self, directory, body):
        path = self.root / directory / "TEST-example.xml"
        path.parent.mkdir(parents=True)
        path.write_text(f"<testsuite>{body}</testsuite>")

    def test_host_includes_app_and_kmp_but_excludes_ios(self):
        self.report("androidApp/build/test-results/testDebugUnitTest", "<testcase/>")
        self.report("feature/viewer/build/test-results/testAndroidHostTest",
                    "<testcase><failure/></testcase><testcase><skipped/></testcase>")
        self.report("domain/activity/build/test-results/iosSimulatorArm64Test", "<testcase><error/></testcase>")
        self.assertEqual({"passed": 1, "failed": 1, "skipped": 1}, summarize(self.root, "host"))
        self.assertEqual({"failed": 1}, summarize(self.root, "ios"))

    def test_connected_reports_include_nested_device_directories(self):
        self.report("androidApp/build/outputs/androidTest-results/connected/debug", "<testcase/>")
        self.report("core/storage/build/outputs/androidDeviceTest-results/connected/androidMain", "<testcase/>")
        self.assertEqual({"passed": 2}, summarize(self.root, "android"))
        self.assertFalse(summarize(self.root, "host"))
