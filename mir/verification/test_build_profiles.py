# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Exercise Mir configuration without compiling an app or requiring a Bmaps checkout."""

import os
from pathlib import Path
import shutil
import subprocess
import sys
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
                def direct = root.providers.gradleProperty('mir.direct').orNull == 'true'
                assert sources.contains('MirDirectAndroidNative.kt') == direct
                if (direct) {
                    assert root.findProject(':android-sample') == null
                    def nativeModule = root.project(':mir-android-native').android
                    assert nativeModule.buildTypes.release.externalNativeBuild.cmake.targets.contains('mir_direct')
                }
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
            (scratch / 'build.gradle').write_text("""
tasks.register('verifyMirSubstitution') {
    dependsOn gradle.includedBuild('atlas').task(':verifyMirProfile')
    doLast {
        def runtime = configurations.detachedConfiguration(
            dependencies.create("bes.max.mir:mir-compose:${providers.gradleProperty('consumerVersion').get()}")
        )
        runtime.attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage, Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category, Category.LIBRARY))
            attribute(Attribute.of('org.jetbrains.kotlin.platform.type', String), 'jvm')
        }
        def resolved = runtime.incoming.resolutionResult.root.dependencies
        assert resolved.size() == 1
        def dependency = resolved.first()
        assert dependency.selected.id.build.buildPath == ':atlas'
        assert dependency.selected.id.projectPath == ':mir-compose'
    }
}
""")
            gradle = os.environ.get('GRADLE', 'gradle')
            task = ':verifyMirSubstitution' if included else ':verifyMirProfile'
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
        self.verify('-PconsumerVersion=0.1.0-SNAPSHOT', included=True)

    def test_standalone(self):
        self.verify()

    def test_direct_without_sample_modules(self):
        self.verify('-Pmir.direct=true', '-Pmir.driver=direct', '-PconsumerVersion=0.1.0-SNAPSHOT', included=True)
        self.verify('-Pmir.direct=true', '-Pmir.renderer=false', error='mir.direct requires mir.renderer')

    def test_portable(self):
        self.verify('-Pmir.mobile=false')

    def test_headless_mobile(self):
        self.verify('-Pmir.renderer=false')

    def test_reject_inconsistent_requests(self):
        self.verify('-Pmir.mobile=false', '-Pmir.renderer=true', error='mir.renderer requires mir.mobile')
        self.verify('-Pmir.mobile=maybe', error='mir.mobile must be true or false')


class AppleRendererLinkage(unittest.TestCase):
    @unittest.skipUnless(sys.platform == 'darwin', 'requires Xcode and the Android SDK')
    def test_archive_tools_without_shell_path(self):
        gradle = shutil.which(os.environ.get('GRADLE', 'gradle'))
        self.assertIsNotNone(gradle, 'Set GRADLE to the Gradle wrapper path')
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / 'CMakeLists.txt').write_text("""
cmake_minimum_required(VERSION 3.22)
project(ToolProbe LANGUAGES NONE)
add_custom_target(mir_core
    COMMAND "${CMAKE_COMMAND}" -E touch "${CMAKE_ARCHIVE_OUTPUT_DIRECTORY}/probe")
""")
            script = root / 'probe.gradle'
            script.write_text("""
gradle.projectsEvaluated {
    if (gradle.rootProject.name != 'mir') return
    def probe = new File(System.getenv('MIR_PROBE'))
    gradle.rootProject.project(':mir-core').tasks.named('buildMirArchiveForIosSimulatorArm64') {
        sourceDirectory.set(probe)
        sources.setFrom(new File(probe, 'CMakeLists.txt'))
        cmakeDirectory.set(new File(probe, 'build'))
        archiveDirectory.set(new File(probe, 'archive'))
    }
}
""")
            result = subprocess.run([
                gradle, '--offline', '--no-configuration-cache',
                '--max-workers=2', '-I', str(script), '-p', str(MIR),
                ':mir-core:buildMirArchiveForIosSimulatorArm64',
            ], env=dict(os.environ, MIR_PROBE=tmp, PATH='/usr/bin:/bin:/usr/sbin:/sbin'),
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            self.assertEqual(0, result.returncode, result.stdout[-2400:])
            self.assertTrue((root / 'archive/probe').is_file())

    def test_mobile_consumer_inherits_frameworks_from_interop_definition(self):
        bindings = MIR / 'mir-core/src/nativeInterop/cinterop'
        def options(name):
            lines = (bindings / name).read_text().splitlines()
            return next(line.split('=', 1)[1].split() for line in lines if line.startswith('linkerOpts'))

        self.assertNotIn('-framework', options('mir.def'))
        flags = options('mir-renderer.def')
        frameworks = {flags[i + 1] for i, flag in enumerate(flags) if flag == '-framework'}
        self.assertTrue({'OpenGLES', 'Metal', 'UIKit', 'QuartzCore', 'CoreGraphics',
                         'Foundation', 'CoreFoundation'} <= frameworks)
        self.assertTrue({'-lc++', '-lz'} <= set(flags))
