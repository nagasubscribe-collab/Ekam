plugins {
  alias(ekam.plugins.android.application)
  alias(ekam.plugins.kotlin.compose)
}

android {
  namespace = "com.example.ekamtodo"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.example.ekamtodo"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro",
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }
}

dependencies {
  // Ekam artifacts resolve from the repository's composite source build (see settings.gradle.kts).
  implementation(platform(ekam.ekam.bom))
  implementation(ekam.ekam.core)
  implementation(ekam.ekam.android)

  // Compose & AndroidX UI dependencies (aligned by ekam-bom + ekam-catalog)
  implementation(platform(ekam.androidx.compose.bom))
  implementation(ekam.androidx.activity.compose)
  implementation(ekam.androidx.compose.ui)
  implementation(ekam.androidx.compose.material3)
  implementation(ekam.androidx.compose.material.icons.core)
  implementation(ekam.androidx.lifecycle.viewmodel.compose)
  implementation(ekam.kotlinx.coroutines.android)

  // Layer 1 JVM store testing against the same Ekam source revision.
  testImplementation(ekam.ekam.testing)
  testImplementation(ekam.junit)
  testImplementation(ekam.kotlinx.coroutines.test)
}
