import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  `kotlin-dsl`
  `maven-publish`
}

group = "com.ekam.mvi.buildlogic"
version = providers.environmentVariable("EKAM_PUBLISH_VERSION").orElse(libs.versions.ekam).get()

java {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_17)
  }
}

dependencies {
  compileOnly(libs.android.gradlePlugin)
  compileOnly(libs.kotlin.gradlePlugin)
  compileOnly(libs.compose.gradlePlugin)
  implementation(libs.detekt.gradlePlugin)
}

gradlePlugin {
  plugins {
    register("ekamKotlinLibrary") {
      id = "ekam.kotlin.library"
      implementationClass = "com.ekam.mvi.buildlogic.EkamKotlinLibraryConventionPlugin"
      displayName = "Ekam Kotlin JVM Library Convention"
      description = "Configures a pure-Kotlin, KMP-ready JVM library module for Ekam MVI."
    }
    register("ekamAndroidLibrary") {
      id = "ekam.android.library"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidLibraryConventionPlugin"
      displayName = "Ekam Android Library Convention"
      description = "Configures an AGP 9 Android library module with standard Ekam SDK and test defaults."
    }
    register("ekamAndroidCompose") {
      id = "ekam.android.compose"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidComposeConventionPlugin"
      displayName = "Ekam Android Compose Convention"
      description = "Enables Jetpack Compose, Material 3, and preview tooling."
    }
    register("ekamAndroidFeature") {
      id = "ekam.android.feature"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidFeatureConventionPlugin"
      displayName = "Ekam Android Feature Module Convention"
      description = "One-line convention plugin wiring Compose, Ekam MVI core/platform/android, Navigation, and test harnesses."
    }
    register("ekamAndroidApplication") {
      id = "ekam.android.application"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidApplicationConventionPlugin"
      displayName = "Ekam Android Host Application Convention"
      description = "Configures host app SDK and Compose defaults while preserving host signing configs."
    }
    register("ekamMavenPublish") {
      id = "ekam.maven.publish"
      implementationClass = "com.ekam.mvi.buildlogic.EkamMavenPublishConventionPlugin"
      displayName = "Ekam Maven Publish Convention"
      description = "Publishes Ekam library AARs, JARs, and POM metadata to Maven Local or remote repositories."
    }
  }
}

publishing {
  repositories {
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/nagasubscribe-collab/Ekam")
      credentials {
        username = providers.environmentVariable("GITHUB_ACTOR").orElse("").get()
        password = providers.environmentVariable("GITHUB_TOKEN").orElse("").get()
      }
    }
  }
}
