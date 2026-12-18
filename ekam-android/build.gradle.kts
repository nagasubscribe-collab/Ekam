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
  namespace = "com.ekam.mvi.android"
}

dependencies {
  add("lintPublish", projects.ekamLint)
  api(projects.ekamCore)
  api(projects.ekamPlatform)
  api(libs.androidx.lifecycle.runtime.compose)
  api(libs.androidx.lifecycle.viewmodel.compose)
  api(libs.androidx.navigation.compose)
  implementation(libs.androidx.core.ktx)
  implementation(libs.kotlinx.coroutines.android)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
}
