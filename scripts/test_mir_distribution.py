# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]


class MirDistributionTest(unittest.TestCase):
    def test_artifact_mode_excludes_composite_and_other_repositories(self):
        settings = (ROOT / "settings.gradle.kts").read_text()
        self.assertIn('providers.gradleProperty("bmaps.mirRepository")', settings)
        self.assertIn('filter { includeGroup("bes.max.mir") }', settings)
        self.assertIn("exclusiveContent {", settings)
        self.assertIn("directory.isAbsolute && directory.isDirectory", settings)
        self.assertRegex(settings, r'if \(mirRepository == null\) \{\s+includeBuild\("mir"\)')
        self.assertIn('providers.gradleProperty("mir.direct")', settings)
        self.assertIn('providers.gradleProperty("mir.driver")', settings)

    def test_isolated_ci_verifies_abi_and_both_consumers(self):
        workflow = (ROOT / ".github/workflows/ci.yml").read_text()
        self.assertIn("bash scripts/ci/mir_distribution.sh", workflow)
        check = (ROOT / "scripts/ci/mir_distribution.sh").read_text()
        for token in ("git archive HEAD mir", ":(exclude)mir", "checkKotlinAbi",
                      "verifyJvmPublication", "verifyAndroidPublication",
                      "linkDebugExecutableIosSimulatorArm64", "bmaps.mirRepository",
                      ":androidApp:assembleDebug", ":shared:compileKotlinIosSimulatorArm64"):
            self.assertIn(token, check)

    def test_production_abi_baselines_cover_the_mobile_and_jvm_targets(self):
        for module in ("mir-core", "mir-compose"):
            api = ROOT / "mir" / module / "api"
            self.assertTrue((api / "jvm" / f"{module}.api").stat().st_size)
            klib = (api / f"{module}.klib.api").read_text()
            self.assertIn("Targets: [iosArm64, iosSimulatorArm64]", klib)
        android = (ROOT / "mir/verification/android-bindings.api").read_text()
        self.assertIn("createMirSession()", android)
        self.assertIn("MirBgfxAndroidNative", android)

    def test_isolated_host_links_shared_and_pins_the_standard_profile(self):
        check = (ROOT / "scripts/ci/mir_distribution.sh").read_text()
        self.assertIn(":shared:linkDebugFrameworkIosSimulatorArm64", check)
        self.assertIn("-Pmir.direct=false", check)
        self.assertIn("-Pmir.mobile=true", check)
        self.assertIn("-Pandroid.injected.testOnly=false", check)

    def test_composite_mode_does_not_fall_back_to_public_mir_coordinates(self):
        settings = (ROOT / "settings.gradle.kts").read_text().split("dependencyResolutionManagement {")[1]
        self.assertIn('excludeGroup("bes.max.mir")', settings)

    def test_consumers_run_after_the_temporary_producer_is_gone(self):
        check = (ROOT / "scripts/ci/mir_distribution.sh").read_text()
        self.assertLess(check.index('test ! -e "$mir"'), check.index('verifyJvmPublication'))
        self.assertIn('test_shared_bgfx_m21_link', check)
