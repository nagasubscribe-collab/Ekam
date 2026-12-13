plugins {
  alias(libs.plugins.ekam.kotlin.library)
}

dependencies {
  api(projects.ekamCore)
  testImplementation(libs.junit)
}
