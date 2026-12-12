plugins {
  `java-platform`
  `maven-publish`
}

val ekamVersion = libs.versions.ekam.get()
group = "com.ekam.mvi"
version = ekamVersion

javaPlatform {
  allowDependencies()
}

dependencies {
  api(platform(libs.androidx.compose.bom))
  constraints {
    api(projects.ekamCore)
    api(projects.ekamPlatform)
    api(projects.ekamAndroid)
    api(projects.ekamTesting)
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.coroutines.android)
    api(libs.androidx.lifecycle.runtime.compose)
    api(libs.androidx.lifecycle.viewmodel.compose)
    api(libs.androidx.navigation.compose)
    api(libs.androidx.datastore.preferences)
    api(libs.androidx.work.runtime.ktx)
    api(libs.okhttp)
  }
}

publishing {
  publications {
    create<MavenPublication>("mavenBom") {
      from(components["javaPlatform"])
      groupId = "com.ekam.mvi"
      artifactId = "ekam-bom"
      version = ekamVersion
      pom {
        name.set("Ekam MVI Bill of Materials")
        description.set("Aligned dependency matrix for all Ekam MVI 1.0 framework and runtime modules.")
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
