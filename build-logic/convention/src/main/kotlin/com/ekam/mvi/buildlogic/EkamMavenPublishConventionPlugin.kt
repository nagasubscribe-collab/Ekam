package com.ekam.mvi.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.GradleException
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.withType
import org.gradle.plugins.signing.SigningExtension
import java.net.URI

/**
 * Unified Gradle convention plugin (`ekam.maven.publish`) configuring Maven publications,
 * sources/javadoc JARs, complete Apache 2.0 POM metadata, GPG artifact signing, and remote
 * repositories (GitHub Packages + optional custom Maven endpoint) across all 4 Ekam module types:
 *
 * - Android libraries (`com.android.library` → `release` variant + `-sources.jar` + `-javadoc.jar`)
 * - Pure Kotlin/JVM libraries (`org.jetbrains.kotlin.jvm` → `java` component + `-sources.jar` + `-javadoc.jar`)
 * - Maven BOM (`java-platform` → `javaPlatform` component)
 * - Gradle Version Catalog (`version-catalog` → `versionCatalog` component)
 *
 * Environment / Gradle property controls:
 * - `EKAM_PUBLISH_GROUP` — Overrides default groupId (`com.ekam.mvi`)
 * - `EKAM_PUBLISH_VERSION` — Overrides version from `libs.versions.toml`
 * - `GITHUB_ACTOR` / `GITHUB_TOKEN` (or `GPR_USER` / `GPR_KEY`) — Credentials for `GitHubPackages`
 * - `EKAM_GITHUB_PACKAGES_URL` — Overrides default `https://maven.pkg.github.com/nagasubscribe-collab/Ekam`
 * - `EKAM_MAVEN_URL` / `EKAM_MAVEN_USERNAME` / `EKAM_MAVEN_PASSWORD` — Optional extra Maven repo
 * - `SIGNING_KEY` / `SIGNING_PASSWORD` (and optional `SIGNING_KEY_ID`) — Enables ASCII-armored GPG signing
 */
class EkamMavenPublishConventionPlugin : Plugin<Project> {
  override fun apply(target: Project) {
    with(target) {
      pluginManager.apply("maven-publish")
      pluginManager.apply("signing")

      val publishGroup = providers.environmentVariable("EKAM_PUBLISH_GROUP")
        .orElse(providers.gradleProperty("ekam.publish.group"))
        .orNull
        ?.takeIf { it.isNotBlank() }
        ?: "com.ekam.mvi"

      val publishVersion = providers.environmentVariable("EKAM_PUBLISH_VERSION")
        .orElse(providers.gradleProperty("ekam.publish.version"))
        .orNull
        ?.takeIf { it.isNotBlank() }
        ?: ekamLibs.findVersion("ekam").get().requiredVersion

      group = publishGroup
      version = publishVersion

      val githubPackagesUrl = providers.environmentVariable("EKAM_GITHUB_PACKAGES_URL")
        .orNull
        ?.takeIf { it.isNotBlank() }
        ?: "https://maven.pkg.github.com/nagasubscribe-collab/ekam"
      val githubUser = providers.environmentVariable("GITHUB_ACTOR")
        .orElse(providers.environmentVariable("GPR_USER"))
        .orElse(providers.gradleProperty("gpr.user"))
        .orNull
        ?.takeIf { it.isNotBlank() }
        ?: "nagasubscribe-collab"
      val githubToken = providers.environmentVariable("GITHUB_TOKEN")
        .orElse(providers.environmentVariable("GPR_KEY"))
        .orElse(providers.gradleProperty("gpr.key"))
        .orNull

      val mavenUrl = providers.environmentVariable("EKAM_MAVEN_URL").orNull
      val mavenUser = providers.environmentVariable("EKAM_MAVEN_USERNAME").orNull
      val mavenPassword = providers.environmentVariable("EKAM_MAVEN_PASSWORD").orNull

      val signingKey = providers.environmentVariable("SIGNING_KEY")
        .orElse(providers.gradleProperty("signingKey"))
        .orNull
        ?.replace("\r\n", "\n")
        ?.replace("\\n", "\n")
        ?.trim()
      val signingKeyId = providers.environmentVariable("SIGNING_KEY_ID")
        .orElse(providers.gradleProperty("signingKeyId"))
        .orNull
        ?.trim()
        ?.removePrefix("0x")
        ?.removePrefix("0X")
        ?.takeIf { it.isNotBlank() }
        ?.takeLast(8)
      val signingPassword = providers.environmentVariable("SIGNING_PASSWORD")
        .orElse(providers.gradleProperty("signingPassword"))
        .orNull
        ?.trimEnd('\r', '\n')

      val configureReposAndSigning: () -> Unit = {
        extensions.configure<PublishingExtension> {
          configureRepositories(
            githubPackagesUrl = githubPackagesUrl,
            githubUser = githubUser,
            githubToken = githubToken,
            remoteUrl = mavenUrl,
            remoteUser = mavenUser,
            remotePassword = mavenPassword,
          )
        }
        configureGpgSigning(signingKey, signingKeyId, signingPassword)
      }

      pluginManager.withPlugin("com.android.library") {
        extensions.configure<LibraryExtension> {
          publishing {
            singleVariant("release") {
              withSourcesJar()
              withJavadocJar()
            }
          }
        }

        afterEvaluate {
          extensions.configure<PublishingExtension> {
            publications {
              create<MavenPublication>("release") {
                from(components.getByName("release"))
                groupId = publishGroup
                artifactId = project.name
                version = publishVersion
                configureEkamPom(project.name)
              }
            }
          }
          configureReposAndSigning()
        }
      }

      pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
          withSourcesJar()
          withJavadocJar()
        }

        extensions.configure<PublishingExtension> {
          publications {
            create<MavenPublication>("maven") {
              from(components.getByName("java"))
              groupId = publishGroup
              artifactId = project.name
              version = publishVersion
              configureEkamPom(project.name)
            }
          }
        }
        configureReposAndSigning()
      }

      pluginManager.withPlugin("java-platform") {
        extensions.configure<PublishingExtension> {
          publications {
            create<MavenPublication>("mavenBom") {
              from(components.getByName("javaPlatform"))
              groupId = publishGroup
              artifactId = project.name
              version = publishVersion
              configureEkamPom(
                moduleName = project.name,
                customName = "Ekam MVI Bill of Materials",
                customDescription = "Aligned dependency matrix for all Ekam MVI 1.0 framework and runtime modules.",
              )
            }
          }
        }
        configureReposAndSigning()
      }

      pluginManager.withPlugin("version-catalog") {
        extensions.configure<PublishingExtension> {
          publications {
            create<MavenPublication>("mavenCatalog") {
              from(components.getByName("versionCatalog"))
              groupId = publishGroup
              artifactId = project.name
              version = publishVersion
              configureEkamPom(
                moduleName = project.name,
                customName = "Ekam MVI Version Catalog",
                customDescription = "Centralized Gradle Version Catalog for single-version Ekam MVI and Android dependency upgrades.",
              )
            }
          }
        }
        configureReposAndSigning()
      }
    }
  }

  private fun MavenPublication.configureEkamPom(
    moduleName: String,
    customName: String = "Ekam MVI - $moduleName",
    customDescription: String = "Ekam MVI 1.0 — modular Kotlin Android MVI framework ($moduleName)",
  ) {
    pom {
      name.set(customName)
      description.set(customDescription)
      url.set("https://nagasubscribe-collab.github.io/Ekam/")
      licenses {
        license {
          name.set("The Apache License, Version 2.0")
          url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
          distribution.set("repo")
        }
      }
      developers {
        developer {
          id.set("nagasubscribe-collab")
          name.set("Ekam MVI Contributors")
          url.set("https://github.com/nagasubscribe-collab")
        }
      }
      scm {
        connection.set("scm:git:git://github.com/nagasubscribe-collab/Ekam.git")
        developerConnection.set("scm:git:ssh://github.com/nagasubscribe-collab/Ekam.git")
        url.set("https://github.com/nagasubscribe-collab/Ekam")
      }
    }
  }

  private fun PublishingExtension.configureRepositories(
    githubPackagesUrl: String,
    githubUser: String,
    githubToken: String?,
    remoteUrl: String?,
    remoteUser: String?,
    remotePassword: String?,
  ) {
    repositories {
      maven {
        name = "GitHubPackages"
        url = URI.create(githubPackagesUrl)
        credentials {
          username = githubUser
          password = githubToken.orEmpty()
        }
      }
      if (!remoteUrl.isNullOrBlank()) {
        maven {
          name = "EkamRemote"
          url = URI.create(remoteUrl)
          if (!remoteUser.isNullOrBlank() && !remotePassword.isNullOrBlank()) {
            credentials {
              username = remoteUser
              password = remotePassword
            }
          }
        }
      }
    }
  }

  private fun Project.configureGpgSigning(
    signingKey: String?,
    signingKeyId: String?,
    signingPassword: String?,
  ) {
    val hasKey = !signingKey.isNullOrBlank()
    // Keep Maven Local usable without secrets, but block every remote Maven publish
    // task before it can upload unsigned artifacts.
    tasks.withType<PublishToMavenRepository>().configureEach {
      doFirst {
        if (!hasKey) {
          throw GradleException(
            "A GPG signing key is required for remote Ekam publication. Configure SIGNING_KEY " +
              "or -PsigningKey before publishing to a Maven repository.",
          )
        }
      }
    }
    extensions.configure<SigningExtension> {
      isRequired = hasKey
      if (hasKey) {
        if (!signingKeyId.isNullOrBlank()) {
          useInMemoryPgpKeys(signingKeyId, signingKey, signingPassword.orEmpty())
        } else {
          useInMemoryPgpKeys(signingKey, signingPassword.orEmpty())
        }
      }
      val publishing = extensions.getByType(PublishingExtension::class.java)
      sign(publishing.publications)
    }
  }
}
