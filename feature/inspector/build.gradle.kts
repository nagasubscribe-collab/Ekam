plugins {
  alias(libs.plugins.ekam.android.feature)
}

android {
  namespace = "com.ekam.mvi.feature.inspector"
}

dependencies {
  implementation(projects.ekamCore)
  implementation(projects.ekamFlowModel)
  implementation(projects.ekamInspectorRuntime)
}
