pluginManagement {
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

// Build the sample against the exact Ekam source revision checked out by the parent repository.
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
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
  versionCatalogs {
    create("ekam") {
      from(files("../../gradle/libs.versions.toml"))
    }
  }
}

rootProject.name = "EkamWeatherSample"
include(":app")
