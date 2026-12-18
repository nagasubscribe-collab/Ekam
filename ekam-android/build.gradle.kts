plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.android.compose)
  alias(libs.plugins.ekam.maven.publish)
}

android {
  namespace = "com.ekam.mvi.android"
}

dependencies {
  // Package Ekam custom lint checks in the published Android AAR.
  lintPublish(project(":ekam-lint"))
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
