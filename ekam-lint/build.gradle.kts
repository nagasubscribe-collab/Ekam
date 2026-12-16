plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.ekam.maven.publish)
}

dependencies {
  compileOnly(libs.lint.api)
  testImplementation(libs.lint.api)
  testImplementation(libs.lint.tests)
  testImplementation(libs.junit)
}
