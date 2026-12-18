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

ROOT = Path(__file__).resolve().parents[2]
CHECK = Path(__file__).with_name("check_shared_bgfx_link.py")
PROBE = "_mir_probe_start"
BGFX = "__ZN4bgfx4initERKNS_4InitE"


class SharedBgfxLinkTest(unittest.TestCase):
    def check_framework(self, defined, undefined):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            framework = path / "SharedMirLinkSmoke.framework"
            framework.mkdir()
            (framework / "SharedMirLinkSmoke").touch()
            xcrun = path / "xcrun"
            xcrun.write_text(
                "#!/bin/sh\n"
                '[ "$1" = nm ] && [ -f "$3" ] || exit 2\n'
                'case "$2" in\n'
                '  -jU) printf "%s\\n" "$DEFINED" ;;\n'
                '  -ju) printf "%s\\n" "$UNDEFINED" ;;\n'
                '  *) exit 2 ;;\n'
                "esac\n"
            )
            xcrun.chmod(0o755)
            return subprocess.run(
                [sys.executable, "-B", str(CHECK), str(framework)],
                env={
                    **os.environ,
                    "PATH": f"{path}:{os.environ['PATH']}",
                    "DEFINED": "\n".join(defined),
                    "UNDEFINED": "\n".join(undefined),
                },
                text=True,
                capture_output=True,
            )

    def test_accepts_defined_probe_and_bgfx_with_system_imports(self):
        result = self.check_framework([PROBE, BGFX], ["_MTLCreateSystemDefaultDevice"])
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_rejects_missing_or_undefined_symbols(self):
        for defined, undefined, missing in (
            ([BGFX], [], PROBE),
            ([PROBE], [BGFX], BGFX),
            ([PROBE, BGFX], ["__ZN4bgfx8shutdownEv"], "__ZN4bgfx8shutdownEv"),
            ([PROBE, BGFX], ["_mir_probe_stop"], "_mir_probe_stop"),
        ):
            with self.subTest(defined=defined, undefined=undefined):
                result = self.check_framework(defined, undefined)
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn(missing, result.stderr)

    def test_shared_has_opt_in_link_root_and_composite_dependency(self):
        convention = (ROOT / "build-logic/src/main/kotlin/app.shared.gradle.kts").read_text()
        catalog = (ROOT / "gradle/libs.versions.toml").read_text()
        self.assertIn('gradleProperty("mir.linkSmoke")', convention)
        self.assertIn('if (mirLinkSmoke)', convention)
        self.assertIn('gradleProperty("mir.mobile")', convention)
        self.assertIn('gradleProperty("mir.samples")', convention)
        self.assertIn('framework("mirLinkSmoke",', convention)
        self.assertIn('baseName = "SharedMirLinkSmoke"', convention)
        self.assertIn('isStatic = false', convention)
        self.assertIn(f'"-u", "{PROBE}"', convention)
        self.assertIn('sourceSets.named("iosMain")', convention)
        self.assertIn('api(mirCore)', convention)
        self.assertIn('export(mirCore)', convention)
        self.assertIn('module = "bes.max.mir:mir-core"', catalog)


if __name__ == "__main__":
    unittest.main()
