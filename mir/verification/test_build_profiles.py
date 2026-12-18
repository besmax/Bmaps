# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Exercise Mir configuration without compiling an app or requiring a Bmaps checkout."""

import os
from pathlib import Path
import subprocess
import tempfile
import unittest

MIR = Path(__file__).resolve().parents[1]
CHECK = """
gradle.projectsEvaluated {
    def root = gradle.rootProject
    if (root.name != 'mir') return
    root.tasks.register('verifyMirProfile') {
        doLast {
            def mobile = root.providers.gradleProperty('mir.mobile').orNull != 'false'
            def renderer = mobile && root.providers.gradleProperty('mir.renderer').orNull != 'false'
            assert (root.findProject(':mir-android-native') != null) == mobile
            assert root.findProject(':mir-compose') != null
            def kmp = root.project(':mir-core').kotlin
            assert (kmp.targets.findByName('iosSimulatorArm64') != null) == mobile
            if (mobile) {
                def android = kmp.sourceSets.getByName('androidMain').kotlin
                def sources = android.files.collect { it.name }
                assert sources.contains('MirBgfxAndroidNative.kt') == renderer
                assert !sources.contains('MirDirectAndroidNative.kt')
                assert kmp.sourceSets.getByName('iosMain').kotlin.files.any {
                    it.name == 'MirIosBgfxRaster.kt'
                } == renderer
            }
        }
    }
}
"""


class BuildProfiles(unittest.TestCase):
    def verify(self, *flags, included=False, error=None):
        with tempfile.TemporaryDirectory() as work:
            scratch = Path(work)
            script = scratch / 'verify.gradle'
            script.write_text(CHECK)
            (scratch / 'settings.gradle').write_text(
                "rootProject.name = 'consumer'\nincludeBuild(System.getenv('MIR_SOURCE')) { name = 'atlas' }\n")
            gradle = os.environ.get('GRADLE', 'gradle')
            task = ':atlas:verifyMirProfile' if included else ':verifyMirProfile'
            result = subprocess.run([gradle, '--offline', '--no-configuration-cache', '--max-workers=2',
                                     '-I', str(script), '-p', str(scratch if included else MIR), *flags, task],
                                    env=dict(os.environ, MIR_SOURCE=str(MIR)), text=True,
                                    stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            if error is None:
                self.assertEqual(0, result.returncode, result.stdout[-2400:])
            else:
                self.assertNotEqual(0, result.returncode)
                self.assertIn(error, result.stdout[-2400:])

    def test_renamed_composite(self):
        self.verify(included=True)

    def test_standalone(self):
        self.verify()

    def test_portable(self):
        self.verify('-Pmir.mobile=false')

    def test_headless_mobile(self):
        self.verify('-Pmir.renderer=false')

    def test_reject_inconsistent_requests(self):
        self.verify('-Pmir.mobile=false', '-Pmir.renderer=true', error='mir.renderer requires mir.mobile')
        self.verify('-Pmir.mobile=maybe', error='mir.mobile must be true or false')
