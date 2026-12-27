plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.maven.publish)
}

android {
  namespace = "com.ekam.mvi.platform"
}

dependencies {
  api(projects.ekamCore)
  api(libs.androidx.navigation.compose)
  constraints {
    api(libs.androidx.lifecycle.runtime.compose)
    api(libs.androidx.lifecycle.viewmodel.compose)
    api(libs.androidx.lifecycle.runtime.ktx)
  }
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
