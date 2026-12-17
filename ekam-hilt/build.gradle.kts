plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.maven.publish)
  alias(libs.plugins.google.devtools.ksp)
}

kotlin {
  @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
  abiValidation()
}

android {
  namespace = "com.ekam.mvi.hilt"
}

dependencies {
  api(projects.ekamPlatform)
  implementation(libs.hilt.android)
  ksp(libs.hilt.compiler)

  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.hilt.android.testing)
  testImplementation(libs.androidx.runner)
  testImplementation(libs.androidx.junit)
  kspTest(libs.hilt.compiler)
}
