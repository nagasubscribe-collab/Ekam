plugins {
  alias(libs.plugins.ekam.kotlin.library)
  alias(libs.plugins.ekam.maven.publish)
}

kotlin {
  @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
  abiValidation()
}

dependencies {
  api(projects.ekamCore)
  api(projects.ekamTooling)
  testImplementation(libs.junit)
}
