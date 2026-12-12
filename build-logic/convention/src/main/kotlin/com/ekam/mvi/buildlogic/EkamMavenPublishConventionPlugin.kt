package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import java.net.URI

/**
 * Gradle convention plugin (`ekam.maven.publish`) configuring Maven publications for both Android
 * library modules (publishing the `release` variant with sources JAR) and Kotlin/JVM library
 * modules (publishing the `java` component).
 *
 * Publishes artifacts under `com.ekam.mvi:<module-name>:<ekamVersion>` with Apache 2.0 POM
 * metadata. Optionally registers a remote Maven repository when `EKAM_MAVEN_URL` (and optional
 * `EKAM_MAVEN_USERNAME` / `EKAM_MAVEN_PASSWORD`) environment variables are provided.
 */
class EkamMavenPublishConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("maven-publish")

      val ekamVersion = ekamLibs.findVersion("ekam").get().requiredVersion
      group = "com.ekam.mvi"
      version = ekamVersion

      val mavenUrl = providers.environmentVariable("EKAM_MAVEN_URL").orNull
      val mavenUser = providers.environmentVariable("EKAM_MAVEN_USERNAME").orNull
      val mavenPassword = providers.environmentVariable("EKAM_MAVEN_PASSWORD").orNull

      pluginManager.withPlugin("com.android.library") {
        extensions.configure<LibraryExtension> {
          publishing {
            singleVariant("release") {
              withSourcesJar()
            }
          }
        }

        afterEvaluate {
          extensions.configure<PublishingExtension> {
            publications {
              create<MavenPublication>("release") {
                from(components.getByName("release"))
                groupId = "com.ekam.mvi"
                artifactId = project.name
                version = ekamVersion
                configureEkamPom(project.name)
              }
            }
            configureOptionalRemoteRepo(mavenUrl, mavenUser, mavenPassword)
          }
        }
      }

      pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<PublishingExtension> {
          publications {
            create<MavenPublication>("maven") {
              from(components.getByName("java"))
              groupId = "com.ekam.mvi"
              artifactId = project.name
              version = ekamVersion
              configureEkamPom(project.name)
            }
          }
          configureOptionalRemoteRepo(mavenUrl, mavenUser, mavenPassword)
        }
      }
    }
  }

  private fun MavenPublication.configureEkamPom(moduleName: String) {
    pom {
      name.set("Ekam MVI - $moduleName")
      description.set("Modular, LLM-friendly Android MVI framework ($moduleName)")
      url.set("https://nagasubscribe-collab.github.io/Ekam/")
      licenses {
        license {
          name.set("The Apache License, Version 2.0")
          url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
        }
      }
    }
  }

  private fun PublishingExtension.configureOptionalRemoteRepo(
    url: String?,
    username: String?,
    password: String?,
  ) {
    if (!url.isNullOrBlank()) {
      repositories {
        maven {
          name = "EkamRemote"
          this.url = URI.create(url)
          if (!username.isNullOrBlank() && !password.isNullOrBlank()) {
            credentials {
              this.username = username
              this.password = password
            }
          }
        }
      }
    }
  }
}
