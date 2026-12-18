import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  `kotlin-dsl`
  `maven-publish`
}

dependencyLocking {
  lockAllConfigurations()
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

// Register the convention plugin IDs consumed by the version catalog and module build scripts.
// Without these descriptors the included build contains implementation classes but exposes none
// of the ekam.* plugin IDs to Gradle's plugin resolution.
gradlePlugin {
  plugins {
    register("ekamKotlinLibrary") {
      id = "ekam.kotlin.library"
      implementationClass = "com.ekam.mvi.buildlogic.EkamKotlinLibraryConventionPlugin"
    }
    register("ekamAndroidLibrary") {
      id = "ekam.android.library"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidLibraryConventionPlugin"
    }
    register("ekamAndroidCompose") {
      id = "ekam.android.compose"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidComposeConventionPlugin"
    }
    register("ekamAndroidFeature") {
      id = "ekam.android.feature"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidFeatureConventionPlugin"
    }
    register("ekamAndroidApplication") {
      id = "ekam.android.application"
      implementationClass = "com.ekam.mvi.buildlogic.EkamAndroidApplicationConventionPlugin"
    }
    register("ekamMavenPublish") {
      id = "ekam.maven.publish"
      implementationClass = "com.ekam.mvi.buildlogic.EkamMavenPublishConventionPlugin"
    }
  }
}
