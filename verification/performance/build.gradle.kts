plugins {
  alias(libs.plugins.kotlin.jvm)
  application
}

dependencies {
  implementation(projects.ekamCore)
  implementation(libs.kotlinx.coroutines.core)
}

kotlin {
  jvmToolchain(21)
}

application {
  mainClass.set("com.ekam.verification.performance.MainKt")
}
