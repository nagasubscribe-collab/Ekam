package com.ekam.mvi.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Gradle convention plugin (`ekam.android.feature`) for vertical Ekam MVI feature modules.
 *
 * Composes `ekam.android.library` and `ekam.android.compose`, wires `:ekam-core`, `:ekam-platform`,
 * and `:ekam-android`, adds Lifecycle/Navigation Compose runtime dependencies, and configures the
 * standard `:ekam-testing` + Robolectric + Compose UI test stack.
 */
class EkamAndroidFeatureConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("ekam.android.library")
      pluginManager.apply("ekam.android.compose")

      val libs = ekamLibs
      dependencies {
        add("implementation", project(":ekam-core"))
        add("implementation", project(":ekam-platform"))
        add("implementation", project(":ekam-android"))
        add("implementation", libs.findLibrary("androidx-core-ktx").get())
        add("implementation", libs.findLibrary("androidx-lifecycle-runtime-compose").get())
        add("implementation", libs.findLibrary("androidx-lifecycle-viewmodel-compose").get())
        add("implementation", libs.findLibrary("androidx-navigation-compose").get())
        add("implementation", libs.findLibrary("kotlinx-coroutines-android").get())

        add("testImplementation", project(":ekam-testing"))
        add("testImplementation", libs.findLibrary("junit").get())
        add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
        add("testImplementation", libs.findLibrary("robolectric").get())
        add("testImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
        add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
      }
    }
  }
}
