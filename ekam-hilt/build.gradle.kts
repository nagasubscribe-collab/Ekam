plugins {
  alias(libs.plugins.ekam.android.library)
  alias(libs.plugins.ekam.maven.publish)
  alias(libs.plugins.google.devtools.ksp)
}

android {
  namespace = "com.ekam.mvi.hilt"
}

tasks.withType<Test>().configureEach {
  // Robolectric's default repo1.maven.org endpoint is intermittently unavailable on hosted runners.
  // Keep the runtime SDK fetch on Maven Central's canonical endpoint for deterministic CI.
  systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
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
