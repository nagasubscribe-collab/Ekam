plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.maven.publish)
}

kotlin {
  @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
  abiValidation()
}

android {
  namespace = "com.ekam.mvi.platform"
}

dependencies {
  api(projects.ekamCore)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.okhttp)
  implementation(libs.mlkit.genai.prompt)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
}
