pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

// Build the sample against the exact Ekam source revision checked out by the parent repository.
// This prevents a 1.0 sample from silently compiling against a superseded prototype package artifact.
includeBuild("../..") {
  dependencySubstitution {
    substitute(module("com.ekam.mvi:ekam-bom")).using(project(":ekam-bom"))
    substitute(module("com.ekam.mvi:ekam-core")).using(project(":ekam-core"))
    substitute(module("com.ekam.mvi:ekam-platform")).using(project(":ekam-platform"))
    substitute(module("com.ekam.mvi:ekam-android")).using(project(":ekam-android"))
    substitute(module("com.ekam.mvi:ekam-testing")).using(project(":ekam-testing"))
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
  versionCatalogs {
    create("ekam") {
      from(files("../../gradle/libs.versions.toml"))
    }
  }
}

rootProject.name = "EkamTodoSample"
include(":app")
