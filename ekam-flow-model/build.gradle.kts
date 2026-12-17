plugins {
  alias(libs.plugins.ekam.kotlin.library)
  alias(libs.plugins.ekam.maven.publish)
}

dependencies {
  api(projects.ekamCore)
  testImplementation(libs.junit)
}
