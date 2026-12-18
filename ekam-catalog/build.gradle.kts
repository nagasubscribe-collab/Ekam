plugins {
  `version-catalog`
  alias(libs.plugins.ekam.maven.publish)
}

val catalogVersion = providers.gradleProperty("ekam.publish.version")
  .orElse(providers.environmentVariable("EKAM_PUBLISH_VERSION"))
  .orElse("1.0.0")
  .get()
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
