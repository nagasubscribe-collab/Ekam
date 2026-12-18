pluginManagement {
  repositories {
    google()
    mavenLocal()
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    mavenLocal()
    google()
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

rootProject.name = "EkamAndroidConsumerSmoke"
include(":app")
