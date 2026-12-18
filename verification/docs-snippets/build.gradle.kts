plugins {
  alias(libs.plugins.ekam.kotlin.library)
}

dependencies {
  implementation(projects.ekamCore)
  implementation(projects.ekamTooling)
}
