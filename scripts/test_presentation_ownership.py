# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

CHECK = Path(__file__).with_name("check_kotlin_style.py").resolve()


class PresentationOwnershipTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.env = {key: value for key, value in os.environ.items() if not key.startswith("GIT_")}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
        self.git("init", "-q")

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.root, env=self.env, check=True)

    def source(self, name, text):
        path = self.root / "feature/demo/src/commonMain/kotlin/sample" / f"{name}.kt"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def commit_base(self):
        self.git("add", ".")
        self.git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                 "-c", "commit.gpgsign=false", "commit", "-qm", "base", "--allow-empty")

    def mutable_owners(self):
        result = subprocess.run([sys.executable, "-B", str(CHECK)], cwd=self.root, env=self.env,
                                capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        marker = " REVIEW review mutable owner "
        return [line.split(marker, 1)[1] for line in result.stdout.splitlines() if marker in line]

    def test_presentation_properties_and_constructor_parameters(self):
        self.commit_base()
        self.source("Picker", """package sample.presentation
private var pending = false
class Picker(private var selection: Int, val initial: Int) {
    private var draft = 0
    val derived get() = draft
    fun calculate() { var local = 0 }
    private class Session { private var generation = 0 }
}
""")
        self.source("PickerViewModel", """package sample.presentation.route
class PickerViewModel(private var selection: Int) {
    private var draft = 0
}
""")
        self.source("Registry", """package sample.presentation.route
object Registry { private var pending = false }
""")
        self.source("Other", """package sample.presentational
private var pending = false
class Other(private var selection: Int) { private var draft = 0 }
""")
        self.source("OtherViewModel", """package sample.ui
class OtherViewModel { private var draft = 0 }
""")
        self.assertCountEqual([
            "pending", "Picker.selection", "Picker.draft", "Picker.Session.generation",
            "PickerViewModel.selection", "PickerViewModel.draft", "Registry.pending",
            "OtherViewModel.draft",
        ], self.mutable_owners())

    def test_baseline_ignores_line_movement_and_reports_new_owner(self):
        self.source("Picker", """package sample.presentation.route
private var pending = false
class Picker {
    private var draft = 0
}
""")
        self.commit_base()
        self.source("Picker", """
package sample.presentation.route
private var pending = false
class Picker {
    private var draft = 0
    private var selection = 0
}
""")
        self.assertEqual(["Picker.selection"], self.mutable_owners())

    def test_move_into_presentation_excludes_contract_declarations(self):
        base = """package sample.ui
interface Contract { var key: Int }
private var pending = false
"""
        self.source("Contract", base)
        self.commit_base()
        self.source("Contract", base.replace("sample.ui", "sample.presentation"))
        self.source("AbstractOwner", """package sample.presentation
abstract class AbstractOwner { abstract var value: Int }
""")
        self.source("PlatformOwner", """package sample.presentation
expect class PlatformOwner { var value: Int }
""")
        self.assertEqual(["pending"], self.mutable_owners())
