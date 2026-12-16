plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.ekam.maven.publish)
}

dependencies {
  compileOnly(libs.detekt.api)
  testImplementation(libs.junit)
  testImplementation("dev.detekt:detekt-test:2.0.0-alpha.7")
}
