plugins {
  alias(libs.plugins.ekam.kotlin.library)
  alias(libs.plugins.ekam.maven.publish)
}

kotlin {
  abiValidation()
}

dependencies {
  api(libs.kotlinx.coroutines.core)
  testImplementation(libs.junit)
  testImplementation(libs.moshi.kotlin)
  testImplementation(libs.kotlinx.coroutines.test)
}
