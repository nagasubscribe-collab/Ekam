plugins {
  alias(libs.plugins.ekam.kotlin.library)
  alias(libs.plugins.ekam.maven.publish)
}

dependencies {
  api(libs.kotlinx.coroutines.core)
  testImplementation(libs.junit)
  testImplementation("org.json:json:20240303")
  testImplementation(libs.kotlinx.coroutines.test)
}
