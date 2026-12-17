plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.android.compose)
  alias(libs.plugins.ekam.maven.publish)
}

kotlin {
  @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
  abiValidation()
}

android {
  namespace = "com.ekam.mvi.testing"
}

dependencies {
  api(projects.ekamCore)
  api(projects.ekamPlatform)
  api(projects.ekamAndroid)
  api(libs.junit)
  api(libs.kotlinx.coroutines.test)
  api(libs.androidx.compose.ui.test.junit4)
}
