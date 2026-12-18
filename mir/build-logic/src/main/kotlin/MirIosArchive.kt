/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations

abstract class MirIosArchive @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:Internal
    abstract val sourceDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val sdkPath: Property<String>

    @get:Input
    abstract val cmakeExecutable: Property<String>

    @get:Input
    abstract val ninjaExecutable: Property<String>

    @get:Input
    abstract val deploymentTarget: Property<String>

    @get:Input
    abstract val withSamples: Property<Boolean>

    @get:Input
    abstract val withRenderer: Property<Boolean>

    @get:LocalState
    abstract val cmakeDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val archiveDirectory: DirectoryProperty

    @TaskAction
    fun buildArchive() {
        val build = cmakeDirectory.get().asFile
        val cmake = cmakeExecutable.get()
        val ninja = ninjaExecutable.get()
        for (tool in listOf(cmake, ninja)) {
            check(java.io.File(tool).canExecute()) {
                "Missing executable $tool. Install CMake and Ninja in Android SDK Manager or add them to PATH."
            }
        }
        execOperations.exec {
            commandLine(
                cmake, "-S", sourceDirectory.get().asFile, "-B", build, "-G", "Ninja",
                "-DCMAKE_MAKE_PROGRAM:FILEPATH=$ninja",
                "-DCMAKE_BUILD_TYPE=Release",
                "-DCMAKE_SYSTEM_NAME=iOS",
                "-DCMAKE_OSX_SYSROOT=${sdkPath.get()}",
                "-DCMAKE_OSX_ARCHITECTURES=arm64",
                "-DCMAKE_OSX_DEPLOYMENT_TARGET=${deploymentTarget.get()}",
                "-DCMAKE_ARCHIVE_OUTPUT_DIRECTORY=${archiveDirectory.get().asFile}",
                "-DBUILD_TESTING=OFF",
                "-DMIR_BGFX_PROBE=" + if (withSamples.get()) "ON" else "OFF",
                "-DMIR_RENDERER=" + if (withRenderer.get()) "ON" else "OFF",
            )
        }
        execOperations.exec {
            commandLine(cmake, "--build", build, "--target", "mir_core", "--parallel", "3")
        }
    }
}
