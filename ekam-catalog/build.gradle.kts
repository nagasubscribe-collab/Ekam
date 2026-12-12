plugins {
  `version-catalog`
  `maven-publish`
}

val ekamVersion = libs.versions.ekam.get()
group = "com.ekam.mvi"
version = ekamVersion

catalog {
  versionCatalog {
    from(files("../gradle/libs.versions.toml"))
  }
}

publishing {
  publications {
    create<MavenPublication>("mavenCatalog") {
      from(components["versionCatalog"])
      groupId = "com.ekam.mvi"
      artifactId = "ekam-catalog"
      version = ekamVersion
      pom {
        name.set("Ekam MVI Version Catalog")
        description.set("Centralized Gradle Version Catalog for single-version Ekam MVI and Android dependency upgrades.")
        url.set("https://nagasubscribe-collab.github.io/Ekam/")
        licenses {
          license {
            name.set("The Apache License, Version 2.0")
            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
          }
        }
      }
    }
  }
}
