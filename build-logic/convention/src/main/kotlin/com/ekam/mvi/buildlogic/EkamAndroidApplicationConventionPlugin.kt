package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * Gradle convention plugin (`ekam.android.application`) configuring Android application modules.
 *
 * Applies `com.android.application` and `ekam.android.compose`, standardizes SDK targets
 * (`minSdk = 24`, `targetSdk = 36`), enables Java 11 bytecode compatibility and `BuildConfig`,
 * and configures unit tests to include Android resources for Robolectric.
 */
class EkamAndroidApplicationConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.application")
      pluginManager.apply("ekam.android.compose")
      pluginManager.apply("dev.detekt")

      extensions.configure<ApplicationExtension> {
        defaultConfig {
          minSdk = 24
          targetSdk = 36
        }
        lint {
          abortOnError = true
          checkReleaseBuilds = true
        }
        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }
        buildFeatures {
          buildConfig = true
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
