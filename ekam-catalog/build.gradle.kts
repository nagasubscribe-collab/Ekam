plugins {
  `version-catalog`
  alias(libs.plugins.ekam.maven.publish)
}

// The publication convention has already resolved project.version using the same
// EKAM_PUBLISH_VERSION / ekam.publish.version precedence as every other module.
val catalogVersion = project.version.toString()
val catalogTemplate = file("gradle/libs.versions.toml")
val generatedCatalog = layout.buildDirectory.file("generated/ekam-catalog/libs.versions.toml").get().asFile
generatedCatalog.parentFile.mkdirs()
generatedCatalog.writeText(
  catalogTemplate.readText().replace(
    "ekam = \"__EKAM_VERSION__\"",
    "ekam = \"$catalogVersion\"",
  ),
)

catalog {
  versionCatalog {
    from(files(generatedCatalog))
  }
}
