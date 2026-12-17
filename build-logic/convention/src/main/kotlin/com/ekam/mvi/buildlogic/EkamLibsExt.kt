package com.ekam.mvi.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/**
 * Resolves the root Gradle Version Catalog named `libs` (`gradle/libs.versions.toml`) for use
 * inside Ekam's precompiled convention plugins.
 */
internal val Project.ekamLibs: VersionCatalog
  get() = extensions.getByType<VersionCatalogsExtension>().named("libs")
