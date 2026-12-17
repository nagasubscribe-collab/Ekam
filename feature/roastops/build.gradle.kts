plugins {
  alias(libs.plugins.ekam.android.feature)
}

android {
  namespace = "com.ekam.mvi.feature.roastops"
}

dependencies {
  implementation(projects.ekamCore)
  implementation(projects.ekamInspectorRuntime)
}
