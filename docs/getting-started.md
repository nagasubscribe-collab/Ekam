# Getting Started (5 Minutes)

> **New to MVI or Stores?** Read **[Core Concepts (Beginner's Guide)](core-concepts.md)** first for a 5-minute plain-English explanation of what a Store is, when to use it, and how Ekam compares to MVVM.

This guide takes you from zero to a running Ekam MVI 1.0 Android feature with platform ports and fast local tests.

## Prerequisites

- **Android Studio** (Meerkat / Narwhal or newer) with JDK 17+
- **Android minSdk 24+**, Jetpack Compose Material 3, Kotlin Coroutines & Flows

---

## Step 1: Add Ekam to Your Gradle Project

You have two ways to consume Ekam MVI 1.0:

### Option A — 1-Line Feature Convention Plugin (Multi-Module Repos)

If you use Ekam's `build-logic` plugins and published catalog, every new feature module needs only ~8 lines of Gradle:

```kotlin
// feature/profile/build.gradle.kts
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.profile"
}
```

### Option B — Standard Maven BOM (Any Existing Android Project)

First publish Ekam to Maven Local (or your internal Maven repository):

```bash
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-platform:publishToMavenLocal \
  :ekam-android:publishToMavenLocal \
  :ekam-testing:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-catalog:publishToMavenLocal
```

Then add `mavenLocal()` in `settings.gradle.kts` and import the BOM in `app/build.gradle.kts`:

```kotlin
dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-platform")
  implementation("com.ekam.mvi:ekam-android")

  testImplementation("com.ekam.mvi:ekam-testing")
}
```

---

## Step 2: Initialize `EkamPlatform` Once at App Startup

Create a single `EkamPlatform` instance in your `Application` class (or root `Activity`). Every one of the 15 ports ships with a working default — **no `google-services.json`, API keys, or cloud accounts are needed to get started.** Override only the ports you want to back with a cloud or Play vendor (see the full [Built-In Defaults & Setup Requirements](tutorials/05-customizing-platform-ports.md#built-in-defaults--setup-requirements) matrix):

```kotlin
class MyApp : Application() {
  lateinit var ekamPlatform: EkamPlatform
    private set

  override fun onCreate() {
    super.onCreate()
    ekamPlatform = EkamPlatform.build(applicationContext) {
      // Override any port here when ready (all 15 have working defaults!)
      // analytics = FirebaseAnalyticsAdapter(Firebase.analytics)
      // featureFlags = LaunchDarklyFeatureFlagsAdapter(ldClient)
      // experiments = StatsigExperimentsAdapter()
      // crashReporter = CrashlyticsAdapter(Firebase.crashlytics)
      // onDeviceAi = HybridOnDeviceAi()
    }
  }
}
```

Expose `ekamPlatform` to your Compose tree using `LocalEkamPlatform`:

```kotlin
@Composable
fun MyAppRoot(platform: EkamPlatform) {
  CompositionLocalProvider(LocalEkamPlatform provides platform) {
    MyTheme {
      AppNavHost()
    }
  }
}
```

---

## Step 3: Choose Your Store Tier

Ekam supports **two interoperable tiers** so you never pay for ceremony you don't need:

| Need | Use This | Boilerplate |
| :--- | :--- | :--- |
| Local UI toggles, filters, steppers, simple dialogs | **Tier 1: `ekamStore { }`** | ~12 lines |
| Network calls, search debounce, checkout, pagination, AI streaming, WorkManager | **Tier 2: Full `EkamStore` (`Contract` + `Store` + `Screen`)** | 3 clean files |

Both tiers compile down to the exact same `EkamStore` runtime and automatically get:
- `StateFlow` state updates
- Buffered `Channel` one-shot effects
- `TimeTravelObserver` + AI Trace JSON export
- `StrictModeValidator` immutability checks
- `SavedStateHandle` process-death persistence

---

## Step 4: Verify Everything Locally (No Emulator Needed)

Run Ekam's built-in Layer 1 (pure JVM) and Layer 2 (BDD Compose Robot on Robolectric) test suite:

```bash
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
```

Now head to **[Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md)** to build a complete screen step-by-step!
