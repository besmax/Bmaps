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


class KotlinStyleTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.git("init", "-q")
        self.source("Demo", "class Demo { fun read() = 0\n val legacy = 1 }")
        self.git("add", ".")
        self.git("-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                 "-c", "commit.gpgsign=false", "commit", "-qm", "base")

    def git(self, *args):
        subprocess.run(["git", *args], cwd=self.root, check=True)

    def source(self, name, text, target="commonMain"):
        path = self.root / f"feature/demo/src/{target}/kotlin/sample/ui/{name}.kt"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)

    def check(self, code):
        result = subprocess.run([sys.executable, "-B", str(CHECK)], cwd=self.root,
                                capture_output=True, text=True)
        self.assertEqual(code, result.returncode, result.stdout + result.stderr)
        return result.stdout

    def test_clean_skips_compiler(self):
        from unittest.mock import patch
        with patch.dict(os.environ, JAVA_HOME="/missing"):
            self.assertIn("0 files", self.check(0))

    def test_new_rules_and_unchanged_debt(self):
        self.source("Demo", """package sample.ui
import sample.MapRepository as Source
class Demo {
    fun read() = 1
    val legacy = 1
    init {}
    var late = 2
}
class Extra
""")
        self.source("BadViewModel", """class BadViewModel {
    val state = MutableStateFlow(0)
    private var draft = ""
    private fun save() {}
    fun submit() {}
}""")
        output = self.check(1)
        for word in ("MapRepository", "Extra", "init", "late", "draft", "submit", "MutableStateFlow"):
            self.assertIn(word, output)
        self.assertNotIn("legacy", output)

    def test_comments_nested_variants_tests_and_review_signals(self):
        self.source("Demo", '\nclass Demo { fun read() = 2\n val legacy = 1 }')
        self.git("add", ".")
        self.source("Result", 'sealed interface Result { data object Ok : Result }\nprivate class Detail')
        self.source("GoodViewModel", """// class Other
class GoodViewModel {
    private var work: Job? = null
    init { println("val state = MutableStateFlow(0)") }
    fun refresh() { val local = 1 }
}""")
        self.source("Fixture", "class Bad\nclass Test", "androidHostTest")
        self.assertIn("work", self.check(0))

    def test_malformed_input_fails(self):
        self.source("Broken", "class Broken(")
        self.assertIn("syntax", self.check(1))

    def test_exposed_top_level_and_constructor_flows(self):
        self.source("Counter", """val shared = MutableStateFlow(1)
class Counter(val exposed: MutableStateFlow<Int>, private val hidden: MutableStateFlow<Int>)""")
        output = self.check(1)
        self.assertIn("shared", output)
        self.assertIn("Counter.exposed", output)
        self.assertNotIn("hidden", output)
