import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.tasks.testing.Test

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.kotlin.jvm) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
}

// Guard the lightweight Ekam consumer modules against accidentally acquiring optional Studio tooling.
tasks.register("verifyStudioOptionalDependencies") {
  notCompatibleWithConfigurationCache("Inspects the Gradle project model to verify optional module dependency boundaries.")
  group = "verification"
  description = "Verifies standard consumer project dependency graphs do not pull in Studio tooling runtime or desktop UI."
  doLast {
    val forbiddenProjects = setOf(":ekam-tooling", ":studio:desktop")
    val consumers = listOf(
      ":ekam-core",
      ":ekam-platform",
      ":ekam-android",
      ":ekam-hilt",
      ":ekam-testing",
      ":feature:lab",
      ":feature:adrs",
      ":feature:roastops",
    )
    fun collectProjectDependencies(path: String, visited: MutableSet<String>) {
      if (!visited.add(path)) return
      project(path).configurations.forEach { configuration ->
        // Test fixtures may depend on optional tooling to exercise integration contracts;
        // only production configurations define the consumer dependency boundary.
        if (!configuration.name.contains("test", ignoreCase = true)) {
          configuration.dependencies.withType(ProjectDependency::class.java).forEach { dependency ->
            collectProjectDependencies(dependency.path, visited)
          }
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
    val androidProjects = linkedSetOf<String>()
    collectProjectDependencies(":ekam-android", androidProjects)
    check(":ekam-platform" !in androidProjects) {
      ":ekam-android must remain decoupled from :ekam-platform (resolved: ${androidProjects.joinToString()})"
    }
    logger.lifecycle("Studio and Android/platform optional dependency boundaries verified for ${consumers.joinToString()}")
  }
}
// Robolectric uses JDK internals for Android runtime emulation on Java 21.
// Keep the required module access scoped to test JVMs only.
allprojects {
  dependencyLocking {
    lockAllConfigurations()
  }
  tasks.withType<Test>().configureEach {
    jvmArgs(
      "--add-exports=java.base/jdk.internal.access=ALL-UNNAMED",
      "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
    )
    // Robolectric fetches Android SDK jars itself; avoid repo1.maven.org throttling in CI.
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
    systemProperty("robolectric.dependency.repo.id", "gcsMavenCentralMirror")
  }
}
