package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class EkamAndroidApplicationConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("com.android.application")
      pluginManager.apply("ekam.android.compose")
      pluginManager.apply("dev.detekt")
      rootProject.findProject(":ekam-lint")?.let { lintProject ->
        dependencies { add("lintChecks", lintProject) }
      }
      extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        val projectConfig = rootProject.file("config/detekt/detekt.yml")
        if (projectConfig.isFile) config.setFrom(projectConfig)
      }
      extensions.configure<ApplicationExtension> {
        defaultConfig { minSdk = 24; targetSdk = 36 }
        lint { abortOnError = true; checkReleaseBuilds = true }
        compileOptions {
          sourceCompatibility = JavaVersion.VERSION_11
          targetCompatibility = JavaVersion.VERSION_11
        }
        buildFeatures { buildConfig = true }
        testOptions { unitTests { isIncludeAndroidResources = true } }
      }
    }
  }
}
