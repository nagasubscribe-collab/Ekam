pluginManagement {
  includeBuild("build-logic")
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

rootProject.name = "EkamMVI"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":ekam-core")
include(":ekam-platform")
include(":ekam-hilt")
include(":ekam-android")
include(":ekam-testing")
include(":ekam-flow-model")
include(":ekam-ai-api")
include(":ekam-tooling")
include(":ekam-lint")
include(":ekam-bom")
include(":ekam-catalog")
include(":feature:roastops")
include(":feature:lab")
include(":feature:inspector")
include(":feature:adrs")
include(":verification:performance")
include(":verification:docs-snippets")
include(":studio:desktop")
