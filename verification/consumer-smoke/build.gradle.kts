plugins {
  id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
  id("ekam.kotlin.library") version "2.0.0"
}

dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:2.0.0"))
  implementation("com.ekam.mvi:ekam-core")
}

kotlin {
  jvmToolchain(21)
}
