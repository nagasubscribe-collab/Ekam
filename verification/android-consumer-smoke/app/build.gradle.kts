plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
}

android {
  namespace = "com.ekam.consumer.android"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.ekam.consumer.android"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"
  }

  buildFeatures {
    compose = true
  }

  lint {
    abortOnError = false
    checkReleaseBuilds = true
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }


  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-platform")
  implementation("com.ekam.mvi:ekam-android")
  implementation("com.ekam.mvi:ekam-hilt")
  testImplementation("com.ekam.mvi:ekam-testing")

  implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7")
  implementation(platform("androidx.compose:compose-bom:2024.09.00"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.material3:material3")
}
