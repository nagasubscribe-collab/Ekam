plugins {
  alias(ekam.plugins.android.application) apply false
  alias(ekam.plugins.kotlin.compose) apply false
}

allprojects {
  dependencyLocking {
    lockAllConfigurations()
  }
}
