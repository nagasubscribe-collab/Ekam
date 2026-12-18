# Getting Started (5 Minutes)

> **Version note:** this page describes the superseded prototype package and APIs. For the Ekam 1.0 redesign branch, use the [Ekam 1.0 Getting Started guide](ekam-1.0.md). Do not mix the prototype command/reducer examples below with 1.0 stores.

> **New to MVI or Stores?** Read **[Core Concepts (Beginner's Guide)](core-concepts.md)** first for a 5-minute plain-English explanation of what a Store is, when to use it, and how Ekam compares to MVVM.

This guide takes you from zero to a running Ekam MVI 1.0 Android feature with platform ports and fast local tests.

## Prerequisites

- **Android Studio** (Meerkat / Narwhal or newer) with **JDK 17+** (**JDK 21** recommended for Robolectric API 36 tests)
- **Android minSdk 24+**, Jetpack Compose Material 3, Kotlin Coroutines & Flows

---

## Step 1: Add Ekam `1.0.0` to Your Gradle Project

All 6 Ekam artifacts (`ekam-core`, `ekam-platform`, `ekam-android`, `ekam-testing`, `ekam-bom`, `ekam-catalog`) are published to **GitHub Packages** (`1.0.0`).

### Option A — Install from GitHub Packages (Recommended for Any Existing Android Project)

1. **Add GitHub Packages credentials** to `~/.gradle/gradle.properties` (using a GitHub Personal Access Token (classic) with `read:packages` scope — or set `GITHUB_ACTOR` and `GITHUB_TOKEN` environment variables in CI):

```properties
# ~/.gradle/gradle.properties (never commit to git)
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=ghp_YOUR_READ_PACKAGES_TOKEN
```

2. **Register the repository in `settings.gradle.kts`**:

```kotlin
dependencyResolutionManagement {
  repositories {
    google()
    mavenCentral()
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/nagasubscribe-collab/ekam")
      credentials {
        username = providers.gradleProperty("gpr.user")
          .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        password = providers.gradleProperty("gpr.key")
          .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
      }
    }
  }
}
```

3. **Add the BOM and Ekam modules in `app/build.gradle.kts`**:

```kotlin
dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-platform")
  implementation("com.ekam.mvi:ekam-android")

  testImplementation("com.ekam.mvi:ekam-testing")
}
```

> **Prefer a Version Catalog?** Add `versionCatalogs { create("ekam") { from("com.ekam.mvi:ekam-catalog:1.0.0") } }` in `settings.gradle.kts`, then use `implementation(platform(ekam.ekam.bom))`, `implementation(ekam.ekam.core)`, `implementation(ekam.ekam.platform)`, `implementation(ekam.ekam.android)`, and `testImplementation(ekam.ekam.testing)`. See [Tutorial 6: Gradle Plugins, BOM & Publishing](tutorials/06-gradle-bom-and-publishing.md).

### Option B — 1-Line Feature Convention Plugin (Inside a Multi-Module Ekam Repo)

If you use Ekam's `build-logic` composite build, every new feature module needs only ~8 lines of Gradle:

```kotlin
// feature/profile/build.gradle.kts
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.profile"
}
```

> **Building from source locally?** Run `./gradlew :ekam-core:publishToMavenLocal :ekam-platform:publishToMavenLocal :ekam-android:publishToMavenLocal :ekam-testing:publishToMavenLocal :ekam-bom:publishToMavenLocal :ekam-catalog:publishToMavenLocal` and add `mavenLocal()` in `settings.gradle.kts`.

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

## Step 3: Build a Feature with the Progressive Store DSL

Use one canonical `ekamStore<S, I, E> `DSL for local state, effects, asynchronous work, event sources, persistence, and child-store composition. Start with the smallest state/intent/effect contract and add only the capabilities the feature needs.

```kotlin
data class CounterState(val count: Int = 0) : EkamState

sealed interface CounterIntent : EkamIntent {
  data object Increment : CounterIntent
}

sealed interface CounterEffect : EkamEffect

val counterStore = ekamStore<CounterState, CounterIntent, CounterEffect>(
  name = "CounterStore",
  initialState = CounterState(),
  scope = viewModelScope,
  runtime = runtime,
) {
  on<CounterIntent.Increment> {
    reduce { copy(count = count + 1) }
  }
}
```

For a store with no effects, use the two-type factory `ekamStore<S, I>`; it returns `EkamStore<S, I, Nothing>`. Add `runAsync` for suspending work and result intents, `source` for external flows, `persist` for durable state, and `child` for explicit child-store composition. See [Core Concepts](core-concepts.md) and [Tutorial 1](tutorials/01-first-feature.md) for complete examples.

---

## Step 4: Verify Everything Locally (No Emulator Needed)

Run Ekam's built-in Layer 1 (pure JVM) and Layer 2 (BDD Compose Robot on Robolectric) test suite:

```bash
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
```

Now head to **[Tutorial 1: Build Your First Feature](tutorials/01-first-feature.md)** to build a complete screen step-by-step!
