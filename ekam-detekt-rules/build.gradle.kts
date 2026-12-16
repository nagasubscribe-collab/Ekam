plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.ekam.maven.publish)
}

dependencies {
  compileOnly(libs.detekt.api)
  testImplementation(libs.junit)
  testImplementation(libs.detekt.test)
}
