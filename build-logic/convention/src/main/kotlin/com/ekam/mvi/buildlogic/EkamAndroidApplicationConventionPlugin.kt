package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

class EkamAndroidApplicationConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.application")
      pluginManager.apply("ekam.android.compose")

      extensions.configure<ApplicationExtension> {
        defaultConfig {
          minSdk = 24
          targetSdk = 36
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
