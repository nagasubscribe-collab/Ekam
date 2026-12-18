pluginManagement {
  repositories {
    mavenLocal()
    gradlePluginPortal()
    google()
    maven {
      name = "gcsMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

dependencyResolutionManagement {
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

rootProject.name = "ekam-1.0-external-consumer-smoke"
