# Tutorial 6: Gradle Convention Plugins, BOM & Version Catalog

Ekam MVI 1.0 uses a Now-in-Android-style `build-logic` composite build paired with a publishable **BOM (`:ekam-bom`)** and **Gradle Version Catalog (`:ekam-catalog`)** so scaling to 50+ feature modules requires zero Gradle copy-pasting ([ADR-009](../adr/ADR-009.md)).

---

## 1. The 6 Included Convention Plugins (`build-logic`)

| Plugin ID | Use For | What It Configures Automatically |
| :--- | :--- | :--- |
| `ekam.kotlin.jvm` | Pure Kotlin modules (`:ekam-core`, domain modules) | Kotlin JVM toolchain, Coroutines, JUnit — enforces zero Android imports |
| `ekam.android.library` | Android library modules (`:ekam-platform`, `:ekam-android`) | AGP 9 Android library setup, `minSdk 24`, Kotlin options, test defaults |
| `ekam.android.compose` | Compose-enabled UI modules | Compose compiler plugin, Compose BOM, Material 3, UI tooling |
| `ekam.android.feature` | Feature modules (`:feature:*`) | Applies `ekam.android.library` + `ekam.android.compose` + wires `:ekam-core`, `:ekam-platform`, `:ekam-android`, and `:ekam-testing` |
| `ekam.android.application` | Thin `:app` host module | Android Application config + Compose + Robolectric unit test support |
| `ekam.maven.publish` | Publishable artifacts | Maven Publish coordinates (`com.ekam.mvi:<artifact>:1.0.0`) |

---

## 2. Adding a New Feature Module in 30 Seconds

1. Create `feature/notifications/build.gradle.kts`:

```kotlin
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.notifications"
}
```

2. Register it in `settings.gradle.kts`:

```kotlin
include(":feature:notifications")
```

3. Add your 3 canonical files (`NotificationsContract.kt`, `NotificationsStore.kt`, `NotificationsScreen.kt`) — you're ready to build and test!

---

## 3. Single-Version Upgrades Across Multi-Repo Teams (`:ekam-bom` + `:ekam-catalog`)

Publish all 6 Ekam artifacts to Maven Local (or your company's Artifactory / Nexus / Maven Central):

```bash
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-platform:publishToMavenLocal \
  :ekam-android:publishToMavenLocal \
  :ekam-testing:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-catalog:publishToMavenLocal
```

### Consuming via Published Version Catalog (`settings.gradle.kts`)

```kotlin
dependencyResolutionManagement {
  repositories {
    mavenLocal() // Or your internal Maven repository URL
    google()
    mavenCentral()
  }
  versionCatalogs {
    create("ekam") {
      from("com.ekam.mvi:ekam-catalog:1.0.0")
    }
  }
}
```

Then in any module's `build.gradle.kts`:

```kotlin
dependencies {
  implementation(platform(ekam.bom))
  implementation(ekam.core)
  implementation(ekam.platform)
  implementation(ekam.android)
  testImplementation(ekam.testing)
}
```

When Ekam 1.1.0 ships, teams bump **one single string** (`1.0.0` → `1.1.0`) in `settings.gradle.kts` and every library and plugin updates in lockstep.

Next up: **[AI Coding Tools Guide — Claude Code, Antigravity, OpenCode, VS Code & Cursor](../ai-tools/AI_CODING_TOOLS_GUIDE.md)**.
