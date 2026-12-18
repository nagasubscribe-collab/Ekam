plugins {
  alias(libs.plugins.ekam.kotlin.library)
}

dependencies {
  compileOnly(libs.android.lint.api)
  testImplementation(libs.android.lint.api)
  testImplementation(libs.android.lint.tests)
  testImplementation(libs.junit)
}
