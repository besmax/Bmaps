/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.api.attributes.Usage

gradle.rootProject {
    if (gradle.parent != null) return@rootProject

    val mirCoordinates = if (providers.gradleProperty("mir.mobile").orNull == "false") {
        "bes.max.mir:mir-test-support:0.1.0-portable-SNAPSHOT"
    } else {
        "bes.max.mir:mir-test-support:0.1.0-SNAPSHOT"
    }

    tasks.register("mirStandaloneSmoke") {
        doLast {
            check(rootProject.name == "mir") { "Expected the standalone Mir root" }
            val module = checkNotNull(rootProject.findProject(":mir-test-support")) {
                "The standalone build did not expose :mir-test-support"
            }
            check(module.pluginManager.hasPlugin("mir.jvm-test-support")) {
                "${module.path} did not apply Mir's JVM test support convention"
            }
            check("${module.group}:${module.name}:${module.version}" == mirCoordinates) {
                "Unexpected standalone coordinates for ${module.path}"
            }

            val runtime = module.configurations.getByName("runtimeClasspath")
            check(runtime.incoming.resolutionResult.root.dependencies.isEmpty()) {
                "${module.path} must have an empty library runtime classpath"
            }
            val testRuntime = module.configurations.getByName("testRuntimeClasspath")
            val testGraph = testRuntime.incoming.resolutionResult
            check(testGraph.allDependencies.all { it is ResolvedDependencyResult }) {
                "Unresolved test dependencies: ${testGraph.allDependencies.filterIsInstance<UnresolvedDependencyResult>()}"
            }
            check(testGraph.root.dependencies.map { it.requested.displayName.substringBeforeLast(':') } == listOf("junit:junit")) {
                "Expected JUnit as the only direct test runtime dependency"
            }
            logger.lifecycle("Standalone JVM module verified as $mirCoordinates")
        }
    }

    tasks.register("mirCompositeSmoke") {
        doLast {
            check(rootProject.name == "Bmaps") { "Run the composite smoke check from the Bmaps root" }
            val consumer = rootProject.configurations.detachedConfiguration(
                rootProject.dependencies.create(mirCoordinates)
            )
            consumer.attributes.attribute(Usage.USAGE_ATTRIBUTE, rootProject.objects.named(Usage.JAVA_RUNTIME))
            val dependency = consumer.incoming.resolutionResult.root.dependencies.single()
            check(dependency is ResolvedDependencyResult) {
                "Could not resolve $mirCoordinates: ${(dependency as UnresolvedDependencyResult).failure.message}"
            }
            val component = dependency.selected.id
            check(component is ProjectComponentIdentifier &&
                component.build.buildPath == ":mir" && component.projectPath == ":mir-test-support"
            ) {
                "Expected $mirCoordinates to select :mir:mir-test-support, got ${component.displayName}"
            }
            check(dependency.selected.moduleVersion.toString() == mirCoordinates) {
                "Unexpected composite coordinates: ${dependency.selected.moduleVersion}"
            }
            logger.lifecycle("$mirCoordinates selected ${component.displayName} from the Mir included build")
        }
    }
}
