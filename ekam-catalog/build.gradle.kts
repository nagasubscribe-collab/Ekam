plugins {
  `version-catalog`
  alias(libs.plugins.ekam.maven.publish)
}

catalog {
  versionCatalog {
    from(files("../gradle/libs.versions.toml"))
  }
}
