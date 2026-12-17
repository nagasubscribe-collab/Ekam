package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * Gradle convention plugin (`ekam.android.library`) configuring Android library modules.
 *
 * Applies `com.android.library`, sets `compileSdk = 36` and `minSdk = 24`, automatically attaches
 * `consumer-rules.pro` when present, configures Java 11 compatibility, and enables Android
 * resources in JVM unit tests for Robolectric.
 */
class EkamAndroidLibraryConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.library")
      pluginManager.apply("dev.detekt")

      extensions.configure<LibraryExtension> {
        compileSdk = 36

        defaultConfig {
          minSdk = 24
          testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
          if (file("consumer-rules.pro").exists()) {
            consumerProguardFiles("consumer-rules.pro")
          }
        }

        lint {
          abortOnError = true
          checkReleaseBuilds = true
        }

        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }

        testOptions {
          unitTests {
            isIncludeAndroidResources = true
          }
        }
      }
    }
  }
}
