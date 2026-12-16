import org.gradle.api.artifacts.ProjectDependency

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
  alias(libs.plugins.detekt) apply false
}

// Guard the lightweight Ekam consumer modules against accidentally acquiring optional Studio tooling.
tasks.register("verifyStudioOptionalDependencies") {
  notCompatibleWithConfigurationCache("Inspects the Gradle project model to verify optional module dependency boundaries.")
  group = "verification"
  description = "Verifies standard consumer project dependency graphs do not pull in Studio tooling runtime or desktop UI."
  doLast {
    val forbiddenProjects = setOf(":ekam-inspector-runtime", ":studio:desktop")
    val consumers = listOf(
      ":ekam-core",
      ":ekam-platform",
      ":ekam-android",
      ":ekam-testing",
      ":feature:lab",
      ":feature:adrs",
    )
    fun collectProjectDependencies(path: String, visited: MutableSet<String>) {
      if (!visited.add(path)) return
      project(path).configurations.forEach { configuration ->
        configuration.dependencies.withType(ProjectDependency::class.java).forEach { dependency ->
          collectProjectDependencies(dependency.path, visited)
        }
      }
    }
    consumers.forEach { path ->
      val resolvedProjects = linkedSetOf<String>()
      collectProjectDependencies(path, resolvedProjects)
      val leakedProjects = resolvedProjects.intersect(forbiddenProjects)
      check(leakedProjects.isEmpty()) {
        "$path unexpectedly depends on optional Studio modules: ${leakedProjects.joinToString()}"
      }
    }
    logger.lifecycle("Studio optional dependency boundary verified for ${consumers.joinToString()}")
  }
}

subprojects {
  plugins.withId("com.android.application") {
    project.dependencies.add("lintChecks", project(":ekam-lint"))
  }
  plugins.withId("com.android.library") {
    project.dependencies.add("lintChecks", project(":ekam-lint"))
  }

  if (path != ":ekam-detekt-rules") {
    apply(plugin = "dev.detekt")
    dependencies {
      add("detektPlugins", project(":ekam-detekt-rules"))
    }
  }
}


tasks.register("detektAll") {
  group = "verification"
  description = "Runs Detekt across every project that applies the Ekam rule set."
  dependsOn(subprojects.filter { it.path != ":ekam-detekt-rules" }.map { "${it.path}:detekt" })
}
