plugins {
  `java-platform`
  alias(libs.plugins.ekam.maven.publish)
}

javaPlatform {
  allowDependencies()
}

dependencies {
  api(platform(libs.androidx.compose.bom))
  constraints {
    api(projects.ekamCore)
    api(projects.ekamPlatform)
    api(projects.ekamAndroid)
    api(projects.ekamHilt)
    api(projects.ekamTesting)
    api(projects.ekamAiApi)
    api(projects.ekamFlowModel)
    api(projects.ekamInspectorRuntime)
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.coroutines.android)
    api(libs.androidx.lifecycle.runtime.compose)
    api(libs.androidx.lifecycle.viewmodel.compose)
    api(libs.androidx.navigation.compose)
    api(libs.androidx.datastore.preferences)
    api(libs.androidx.work.runtime.ktx)
    api(libs.okhttp)
  }
}
