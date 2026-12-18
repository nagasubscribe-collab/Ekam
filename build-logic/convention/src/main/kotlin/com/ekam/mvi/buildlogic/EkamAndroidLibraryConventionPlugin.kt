package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.LibraryExtension
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class EkamAndroidLibraryConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.library")
      pluginManager.apply("dev.detekt")
      rootProject.findProject(":ekam-lint")?.let { lintProject ->
        dependencies { add("lintChecks", lintProject) }
      }
      extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(false)
        val projectConfig = rootProject.file("config/detekt/detekt.yml")
        if (projectConfig.isFile) config.setFrom(projectConfig)
      }
      extensions.configure<LibraryExtension> {
        compileSdk = 36
        defaultConfig {
          minSdk = 24
          testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
          if (file("consumer-rules.pro").exists()) consumerProguardFiles("consumer-rules.pro")
        }
        lint {
          abortOnError = true
          checkReleaseBuilds = true
        }
        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }
        testOptions { unitTests { isIncludeAndroidResources = true } }
      }
    }
  }
}
