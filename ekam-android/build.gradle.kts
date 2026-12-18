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
  // AGP requires a single Lint JAR here. A project dependency also exposes the\n  // Kotlin runtime dependency as a second artifact, which AGP rejects while\n  // preparing the published AAR. The detector JAR is the sole published check.\n  lintPublish(files(project(":ekam-lint").tasks.named("jar")))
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
