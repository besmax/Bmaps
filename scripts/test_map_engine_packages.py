# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import re
import unittest


ROOT = Path(__file__).resolve().parents[1]
ENGINE = ROOT / "core/map-engine/src"
PREFIX = "bes.max.bmaps.core.mapengine"


class MapEnginePackagesTest(unittest.TestCase):
    def test_platform_files_and_packages_match(self):
        for path in ENGINE.glob("*/kotlin/**/*.kt"):
            package = ".".join(path.relative_to(ENGINE).parts[2:-1])
            self.assertRegex(path.read_text(), rf"(?m)^package\s+{re.escape(package)}\s*$", str(path))

    def test_capabilities_own_their_implementation(self):
        common = ENGINE / "commonMain/kotlin" / PREFIX.replace(".", "/")
        for group, name in (
            ("vector", "VectorPoiStyle"),
            ("camera", "MapCameraSnapshot"),
            ("projection", "ProjTransformer"),
            ("tiles", "TileSession"),
            ("overlay", "MapMarkerLayer"),
            ("terrain", "FieldTerrain"),
            ("render", "MirGeometry"),
            ("diagnostics", "MapPresentationProfiler"),
        ):
            self.assertTrue((common / group / f"{name}.kt").is_file(), group)

    def test_geographic_and_tile_contracts_are_renderer_independent(self):
        common = ENGINE / "commonMain/kotlin" / PREFIX.replace(".", "/")
        for name in ("Geometry", "WebMercator", "Tiles", "tiles/VectorDetailSource"):
            text = (common / f"{name}.kt").read_text()
            self.assertNotRegex(text, r"(?:bes\.max\.mir\.|androidx\.compose\.)", name)
            self.assertNotRegex(text, rf"{re.escape(PREFIX)}\.(?:render|diagnostics|overlay)\.", name)

    def test_domain_and_ordinary_feature_sources_use_the_map_adapter(self):
        for layer in ("domain", "feature"):
            for path in (ROOT / layer).glob("*/src/*/kotlin/**/*.kt"):
                if path.relative_to(ROOT).parts[3] in ("mirLab", "mirLabTest"):
                    continue
                self.assertNotRegex(path.read_text(), r"\bbes\.max\.mir\.", str(path))
