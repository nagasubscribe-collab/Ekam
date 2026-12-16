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
// This prevents a 2.0 sample from silently compiling against a published 1.x artifact.
includeBuild("../..") {
  dependencySubstitution {
    substitute(module("com.ekam.mvi:ekam-bom")).using(project(":ekam-bom"))
    substitute(module("com.ekam.mvi:ekam-core")).using(project(":ekam-core"))
    substitute(module("com.ekam.mvi:ekam-platform")).using(project(":ekam-platform"))
    substitute(module("com.ekam.mvi:ekam-android")).using(project(":ekam-android"))
    substitute(module("com.ekam.mvi:ekam-testing")).using(project(":ekam-testing"))
    substitute(module("com.ekam.mvi:ekam-catalog")).using(project(":ekam-catalog"))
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
      from("com.ekam.mvi:ekam-catalog:1.0.0")
    }
  }
}

rootProject.name = "EkamTodoSample"
include(":app")
