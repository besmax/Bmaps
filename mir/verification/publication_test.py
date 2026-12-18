# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check publication conventions without publishing, compiling Mir or running a mobile toolchain."""

from io import BytesIO
import os
import runpy
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from zipfile import ZipFile

MIR = Path(__file__).resolve().parents[1]
CHECK = """
gradle.projectsEvaluated {
    def root = gradle.rootProject
    if (root.name != 'mir' && root.name != 'mir-publication-consumer') return
    root.tasks.register('verifyPublicationConfiguration') {
        doLast {
            def mobile = root.providers.gradleProperty('mir.mobile').orNull != 'false'
            def version = root.libs.versions.mir.get()
            if (!mobile) version = version.endsWith('-SNAPSHOT') ? version.replace('-SNAPSHOT', '-portable-SNAPSHOT') : version + '-portable'
            if (root.name == 'mir-publication-consumer') {
                assert (root.findProject(':android') != null) == mobile
                if (!mobile) assert root.buildscript.classLoader.getResource('com/android/build/gradle/AppPlugin.class') == null
                root.allprojects.each { p ->
                    def deps = p.configurations.collectMany { it.dependencies as List }
                    assert deps.any { it.group == 'bes.max.mir' && it.name == 'mir-compose' && it.version == version }
                    assert p.plugins.hasPlugin('org.jetbrains.kotlin.plugin.compose')
                }
                return
            }
            if (!root.providers.gradleProperty('mir.publicationRepository').isPresent()) {
                def lifecycle = root.project(':mir-core').tasks.getByName('publish')
                try {
                    lifecycle.onlyIf.isSatisfiedBy(lifecycle)
                    assert false: "Expected explicit local repository guard"
                } catch (Exception ex) {
                    assert ex.cause instanceof IllegalArgumentException
                    assert ex.cause.message.contains('mir.publicationRepository')
                }
                return
            }
            def repo = new File(root.providers.gradleProperty('mir.publicationRepository').get())
            root.subprojects.each { p ->
                assert p.group == 'bes.max.mir'
                assert p.version == version
                assert p.publishing.repositories*.url == [repo.canonicalFile.toURI()]
                assert p.publishing.publications.every { it.version == version }
            }
            def support = root.project(':mir-test-support')
            def allowed = support.tasks.getByName('publishJavaPublicationToMirLocalRepository')
            assert allowed.onlyIf.isSatisfiedBy(allowed)
            def local = support.tasks.getByName('publishJavaPublicationToMavenLocal')
            allowed.repository.url = new URI('https://example.invalid/repo')
            [local, allowed].each { task ->
                try {
                    task.onlyIf.isSatisfiedBy(task)
                    assert false: "Expected publication guard for ${task.name}"
                } catch (Exception ex) {
                    assert ex.cause instanceof IllegalArgumentException
                    assert ex.cause.message.contains('explicit local')
                }
            }
            def targets = ['kotlinMultiplatform', 'jvm']
            if (mobile) targets += ['android', 'iosArm64', 'iosSimulatorArm64']
            [':mir-core', ':mir-compose'].each {
                assert root.project(it).publishing.publications.names == targets.toSet()
            }
            if (mobile) {
                def notices = root.fileTree('sample-assets/third-party/bgfx').files
                assert !notices.empty
                def aar = root.project(':mir-android-native').tasks.getByName('bundleReleaseAar')
                assert aar.source.files.containsAll(notices)
                def klibs = root.project(':mir-core').tasks.withType(Zip).findAll {
                    it.name.toLowerCase().contains('cinterop') && it.name.endsWith('Klib')
                }
                assert klibs.size() == 2
                assert klibs.every { it.source.files.containsAll(notices) }
            }
        }
    }
}
"""


class PublicationConfiguration(unittest.TestCase):
    def verify(self, *flags, consumer=False, repository=None, error=None):
        with tempfile.TemporaryDirectory() as work:
            scratch = Path(work)
            script = scratch / "verify.gradle"
            script.write_text(CHECK)
            project = MIR
            if consumer:
                project = scratch / "consumer"
                shutil.copytree(MIR / "verification/publication-consumer", project)
                shutil.copytree(MIR / "gradle", project / "gradle")
            gradle = os.environ.get("GRADLE", "gradle")
            result = subprocess.run(
                [gradle, "--offline", "--no-configuration-cache", "--max-workers=2",
                 "-Pandroid.builder.sdkDownload=false", "-I", script, "-p", project,
                 *([] if repository is False else [f"-Pmir.publicationRepository={repository or scratch / 'repository'}"]),
                 *flags, ":verifyPublicationConfiguration"],
                text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            )
            if error is None:
                self.assertEqual(0, result.returncode, result.stdout[-3000:])
            else:
                self.assertNotEqual(0, result.returncode)
                self.assertIn(error, result.stdout[-3000:])

    def test_no_implicit_destination(self):
        self.verify(repository=False)

    def test_mobile(self):
        self.verify()

    def test_portable(self):
        self.verify("-Pmir.mobile=false")

    def test_consumer(self):
        self.verify(consumer=True)
        self.verify("-Pmir.mobile=false", consumer=True)

    def test_reject_other_profiles(self):
        for flag in ("mir.samples=true", "mir.driver=direct", "mir.renderer=false", "mir.compose=false"):
            with self.subTest(flag=flag):
                self.verify("-P" + flag, error="Mir publication requires")

    def test_reject_direct(self):
        self.verify("-Pmir.direct=true", "-Pmir.samples=true", error="Mir publication requires")

    def test_reject_remote_destination(self):
        self.verify(repository="https://example.invalid/repo", error="absolute local directory")


class PublicationArtifacts(unittest.TestCase):
    def setUp(self):
        self.checks = runpy.run_path(str(MIR / "verification/publication_check.py"))
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.work = Path(directory.name)

    def write_package(self, name, files, prefix):
        package = self.work / name
        with ZipFile(package, "w") as archive:
            for path, data in files.items():
                archive.writestr(path, data)
            for notice in (MIR / "sample-assets/third-party/bgfx").glob("*.txt"):
                archive.write(notice, f"{prefix}/mir/third-party/bgfx/{notice.name}")
        return package

    def test_android_graphics(self):
        symbols = b"".join(b"Java_bes_max_mir_graphics_MirBgfxAndroidNative_" + name + b"\0"
                           for name in (b"start", b"resize", b"upload", b"frame", b"stop"))
        files = {f"jni/{abi}/libmir.so": symbols for abi in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")}
        verify = self.checks["verify_android"]
        verify(self.write_package("native.aar", files, "assets"))
        for changes in ({"jni/x86/libmir_direct.so": symbols}, {"jni/x86/libmir.so": b"core"},
                        {"jni/x86/libmir.so": symbols + b"Java_bes_max_mir_sample_ProbeNative_start"}):
            with self.assertRaises(ValueError):
                verify(self.write_package("native.aar", files | changes, "assets"))
        with self.assertRaises(ValueError):
            verify(self.write_package("native.aar", files, "wrong"))

    def test_android_core_excludes_direct(self):
        def core(*classes):
            data = BytesIO()
            with ZipFile(data, "w") as jar:
                for name in classes:
                    jar.writestr(f"bes/max/mir/graphics/{name}.class", b"class")
            with ZipFile(self.work / "core.aar", "w") as aar:
                aar.writestr("classes.jar", data.getvalue())
            return self.work / "core.aar"

        verify = self.checks["verify_android_core"]
        verify(core("MirBgfxAndroidNative"))
        with self.assertRaises(ValueError):
            verify(core())
        with self.assertRaises(ValueError):
            verify(core("MirBgfxAndroidNative", "MirDirectAndroidNative"))

    def test_ios_interop(self):
        target = "ios_simulator_arm64"
        files = {f"default/targets/{target}/included/lib{name}.a": b"!<arch>\nbody"
                 for name in ("mir_core", "bgfx", "bimg", "bx", "mir_bgfx_shaders")}
        flags = ("-lc++ -lz -framework OpenGLES -framework Metal -framework UIKit -framework CoreGraphics "
                 "-framework QuartzCore -framework IOKit -framework CoreFoundation -framework Foundation")
        files["default/manifest"] = f"native_targets={target}\nlinkerOpts={flags}"
        verify = self.checks["verify_interop"]
        package = self.write_package("interop.klib", files, "default/resources")
        verify(package, target)
        with self.assertRaises(ValueError):
            verify(package, "ios_arm64")
        with self.assertRaises(ValueError):
            broken = files["default/manifest"].replace("-framework QuartzCore", "")
            verify(self.write_package("interop.klib", files | {"default/manifest": broken}, "default/resources"), target)
        files.pop(f"default/targets/{target}/included/libbgfx.a")
        with self.assertRaises(ValueError):
            verify(self.write_package("interop.klib", files, "default/resources"), target)

    def test_ios_metadata_selects_interop(self):
        verify = self.checks["interop_metadata"]
        target = "ios_arm64"
        interop = {"url": "mir-core-iosarm64-0.1.0-SNAPSHOT-cinterop-mir.klib", "sha256": "abc"}
        variant = {"attributes": {"org.jetbrains.kotlin.native.target": target, "org.gradle.usage": "kotlin-api"},
                   "files": [interop]}
        self.assertEqual(interop, verify([variant], target))
        with self.assertRaises(ValueError):
            verify([variant], "ios_simulator_arm64")
        with self.assertRaises(ValueError):
            verify([dict(variant, files=[])], target)


class SmokeCommands(unittest.TestCase):
    def commands(self, *args):
        with tempfile.TemporaryDirectory() as work:
            scratch = Path(work)
            for name in ("gradle", "python3"):
                stub = scratch / name
                stub.write_text('#!/bin/sh\necho "$@" >> "$LOG"\n')
                stub.chmod(0o700)
            log = scratch / "commands"
            subprocess.run(
                ["sh", MIR / "verification/publication-smoke.sh", *args], check=True,
                env=dict(os.environ, PATH=f"{scratch}:{os.environ['PATH']}", GRADLE=str(scratch / "gradle"),
                         LOG=str(log)), stdout=subprocess.PIPE,
            )
            return log.read_text().splitlines()

    def test_default_mobile(self):
        producer, checker, consumer = self.commands()
        self.assertIn("publishAllPublicationsToMirLocalRepository", producer)
        self.assertNotIn("mir.renderer", producer)
        self.assertIn("publication_check.py", checker)
        self.assertTrue(checker.endswith(" mobile"))
        for task in ("verifyJvmPublication", ":android:verifyAndroidPublication",
                     "linkDebugExecutableIosArm64", "linkDebugExecutableIosSimulatorArm64"):
            self.assertIn(task, consumer)

    def test_portable(self):
        producer, checker, consumer = self.commands("portable")
        self.assertTrue(checker.endswith(" portable"))
        for command in (producer, consumer):
            self.assertIn("-Pmir.mobile=false", command)
            self.assertIn("--offline", command)
        self.assertTrue(consumer.endswith(" verifyJvmPublication"))
        self.assertNotIn("Ios", consumer)
        self.assertNotIn(":android:", consumer)
