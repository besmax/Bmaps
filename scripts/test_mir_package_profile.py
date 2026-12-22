# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]


class PackageProfileTest(unittest.TestCase):
    def test_import_and_recovery_use_a_frozen_schema(self):
        domain = ROOT / "domain/map-builder/src/commonMain"
        for name in ("LocalPackageRepository.kt", "PackageTransferStorage.kt", "LocalOpenedPackage.kt"):
            source = next(domain.rglob(name)).read_text()
            self.assertNotIn("OfflineVectorStyle", source, name)
            self.assertIn("VectorPackageV1", source)
        profile = next((ROOT / "core/map-engine/src/commonMain").rglob("VectorPackageV1.kt")).read_text()
        self.assertNotIn("OfflineVectorStyle", profile)
        self.assertNotIn("denseVectorLayers", profile)
        self.assertIn("maxTriangles = 16384", profile)
