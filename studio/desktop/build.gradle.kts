import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.compose.multiplatform)
}

dependencies {
  implementation(compose.desktop.currentOs)
  implementation(compose.material3)
  implementation(compose.foundation)
  implementation(compose.ui)
  implementation(projects.ekamInspectorRuntime)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.moshi.kotlin)
  testImplementation(libs.junit)
}

compose.desktop {
  application {
    mainClass = "com.ekam.mvi.studio.MainKt"
    nativeDistributions {
      targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
      packageName = "Ekam Studio"
      packageVersion = "0.1.0"
      description = "Local read-only developer tooling for Ekam MVI"
      vendor = "Ekam"
    }
  }
}
