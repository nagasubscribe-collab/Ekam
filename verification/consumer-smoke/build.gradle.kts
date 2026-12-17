plugins {
  id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
  id("ekam.kotlin.library") version "1.0.0"
}

dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-ai-api")
  implementation("com.ekam.mvi:ekam-flow-model")
  implementation("com.ekam.mvi:ekam-inspector-runtime")
}

kotlin {
  jvmToolchain(21)
}
