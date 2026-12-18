# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

CHECKER = Path(__file__).with_name("check_mir_kdoc.py")


class MirKdocTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.source("mir-compose", "commonMain", "/** Draws the frame. */ fun draw() {}")

    def source(self, module, source_set, text):
        path = self.root / module / "src" / source_set / "kotlin" / "Example.kt"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def check(self):
        return subprocess.run([sys.executable, CHECKER, self.root], capture_output=True, text=True)

    def test_compiler_scopes_and_property_tags(self):
        self.source("mir-core", "commonMain", '''
            /** Camera position.
             * @property x Horizontal coordinate.
             */
            @Deprecated("use another camera")
            data class Camera(
                val x: Double,
                private val secret: Int
            ) {
                /** Rotates by a quarter turn. */
                fun rotate() { class Local(val undocumented: Int) }
                internal class Hidden { fun internalDetail() {} }
            }
            /** Camera projections. */
            enum class Mode { /** Flat surface. */ FLAT, /** Globe. */ GLOBE }
        ''')
        self.source("mir-core", "androidJniHostTest", "class TestOnly")
        result = self.check()
        self.assertEqual(result.returncode, 0, result.stderr + result.stdout)

    def test_reports_qualified_members_including_custom_and_platform_sources(self):
        self.source("mir-core", "mirIos", '''
            /** Pipeline options.
             * @property other A different property.
             */
            class Options(val scale: Double) {
                protected fun update() {}
                companion object { fun create() = Options() }
                constructor() : this(1.0)
                /** Sampling choices. */ enum class Quality { LOW, HIGH }
                /** */ val empty = 0
            }
            internal object Hidden { val shouldBeIgnored = 1 }
        ''')
        self.source("mir-compose", "skiaMain", "typealias FrameId = Long")
        result = self.check()
        self.assertEqual(result.returncode, 1, result.stderr + result.stdout)
        for missing in ("Options.scale", "Options.update", "Options.constructor", "Options.Quality.LOW",
                        "Options.Companion.create", "Options.Quality.HIGH", "Options.empty", "FrameId"):
            self.assertIn(missing, result.stdout)
        self.assertIn("mirIos/kotlin/Example.kt:", result.stdout)
        self.assertNotIn("shouldBeIgnored", result.stdout)

    def test_rejects_an_empty_module_and_malformed_sources(self):
        result = self.check()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("mir-core", result.stderr + result.stdout)
        self.source("mir-core", "commonMain", "/** Broken declaration. */ class Incomplete(")
        result = self.check()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Example.kt:", result.stdout + result.stderr)
