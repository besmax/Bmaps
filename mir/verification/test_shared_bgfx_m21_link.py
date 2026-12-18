# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

import check_shared_bgfx_link

ROOT = Path(__file__).resolve().parents[2]
PROBE = "_mir_probe_start"
M21 = "_mir_bgfx_start"
BGFX = "__ZN4bgfx4initERKNS_4InitE"


class SharedBgfxM21LinkTest(unittest.TestCase):
    def check_framework(self, defined, undefined=()):
        stderr = io.StringIO()
        with (
            patch.object(
                sys, "argv", ["check_shared_bgfx_link.py", "--require-m21", "Smoke.framework"]
            ),
            patch.object(
                check_shared_bgfx_link.subprocess,
                "check_output",
                side_effect=["\n".join(defined), "\n".join(undefined)],
            ),
            redirect_stderr(stderr),
            redirect_stdout(io.StringIO()),
        ):
            try:
                status = check_shared_bgfx_link.main()
            except SystemExit as error:
                status = error.code
        return status, stderr.getvalue()

    def test_requires_both_start_symbols_and_bgfx_init(self):
        symbols = [PROBE, M21, BGFX]
        self.assertEqual(self.check_framework(symbols), (0, ""))
        for missing in symbols:
            with self.subTest(missing=missing):
                status, stderr = self.check_framework([s for s in symbols if s != missing])
                self.assertEqual(status, 1, stderr)
                self.assertIn(missing, stderr)

    def test_rejects_an_undefined_m21_start(self):
        status, stderr = self.check_framework([PROBE, BGFX], [M21])
        self.assertEqual(status, 1, stderr)
        self.assertIn(f"Unresolved Mir or bgfx symbols: {M21}", stderr)

    def test_framework_forces_both_start_symbols_without_iokit(self):
        convention = (ROOT / "build-logic/src/main/kotlin/app.shared.gradle.kts").read_text()
        self.assertNotIn('"IOKit"', convention)
        for symbol in (PROBE, M21):
            with self.subTest(symbol=symbol):
                self.assertIn(f'"-u", "{symbol}"', convention)


if __name__ == "__main__":
    unittest.main()
