package com.ekam.mvi.buildlogic

import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

class EkamKotlinLibraryConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("org.jetbrains.kotlin.jvm")
      pluginManager.apply("dev.detekt")
      extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(false)
        // Standalone consumer builds apply this convention plugin without the Ekam
        // repository's root config. Use the project rules when present; otherwise
        // let Detekt use its built-in defaults for the external-consumer smoke test.
        val projectConfig = rootProject.file("config/detekt/detekt.yml")
        if (projectConfig.isFile) config.setFrom(projectConfig)
      }
      extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
      }
      extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
      }
    }
  }
}
