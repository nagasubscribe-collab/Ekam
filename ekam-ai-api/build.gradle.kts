plugins {
  alias(libs.plugins.ekam.kotlin.library)
}

dependencies {
  api(libs.kotlinx.coroutines.core)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
