plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.maven.publish)
  alias(libs.plugins.kotlin.kapt)
}

android {
  namespace = "com.ekam.mvi.hilt"
}

dependencies {
  api(projects.ekamPlatform)
  implementation(libs.hilt.android)
  kapt(libs.hilt.compiler)

  testImplementation(libs.junit)
  testImplementation(libs.robolectric)
  testImplementation(libs.hilt.android.testing)
  testImplementation(libs.androidx.runner)
  testImplementation(libs.androidx.junit)
  kaptTest(libs.hilt.compiler)
}
