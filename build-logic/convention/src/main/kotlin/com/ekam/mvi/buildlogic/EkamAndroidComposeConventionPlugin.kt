package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Gradle convention plugin (`ekam.android.compose`) enabling Jetpack Compose on either an Android
 * library or Android application module.
 *
 * Applies the Kotlin Compose Compiler plugin, activates `buildFeatures.compose = true`, and adds
 * the standardized Compose BOM, Material 3, Material Icons, and preview tooling dependencies.
 */
class EkamAndroidComposeConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

      extensions.findByType(LibraryExtension::class.java)?.apply {
        buildFeatures {
          compose = true
        }
      }

      extensions.findByType(ApplicationExtension::class.java)?.apply {
        buildFeatures {
          compose = true
        }
      }

      val libs = ekamLibs
      dependencies {
        val bom = libs.findLibrary("androidx-compose-bom").get()
        add("implementation", platform(bom))
        add("implementation", libs.findLibrary("androidx-compose-ui").get())
        add("implementation", libs.findLibrary("androidx-compose-ui-graphics").get())
        add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
        add("implementation", libs.findLibrary("androidx-compose-material3").get())
        add("implementation", libs.findLibrary("androidx-compose-material-icons-core").get())
        add("implementation", libs.findLibrary("androidx-compose-material-icons-extended").get())
        add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
      }
    }
  }
}
