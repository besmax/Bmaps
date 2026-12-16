# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


CHECKER = Path(__file__).with_name("license_headers.py")
HEADER = """/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

"""


class LicenseHeadersTest(unittest.TestCase):
    def test_cpp_sources_and_headers_require_block_notices(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            subprocess.run(["git", "init", "-q", directory], check=True)

            (root / "scripts").mkdir()
            checker = root / "scripts" / CHECKER.name
            shutil.copyfile(CHECKER, checker)
            packaged = root / "feature/shell/src/commonMain/composeResources/files"
            packaged.mkdir(parents=True)
            for original, copy in (
                ("LICENSE", "bmaps_license.txt"),
                ("NOTICE", "bmaps_notice.txt"),
                ("COMMERCIAL-LICENSE.md", "bmaps_commercial_license.txt"),
            ):
                (root / original).write_text(original, encoding="utf-8")
                (packaged / copy).write_text(original, encoding="utf-8")

            for source in ("viewport.cpp", "viewport.hpp"):
                (root / source).write_text("struct Viewport {};\n", encoding="utf-8")

            command = [sys.executable, "-B", str(checker)]
            missing = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(missing.returncode, 1, missing.stdout + missing.stderr)
            for source in ("viewport.cpp", "viewport.hpp"):
                self.assertIn(f"Missing or changed Bmaps header: {source}", missing.stderr)
                (root / source).write_text(HEADER + "struct Viewport {};\n", encoding="utf-8")

            present = subprocess.run(command, capture_output=True, text=True)
            self.assertEqual(present.returncode, 0, present.stdout + present.stderr)


if __name__ == "__main__":
    unittest.main()
