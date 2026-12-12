# Ekam MVI 1.0

**One State. One Truth. Zero Boilerplate.**  
*Ekam* (Sanskrit: एकम् — *"The One / Singular Truth"*) is a modular, **LLM-first** Android MVI framework for Jetpack Compose built for production reliability, vendor independence, and deterministic testing.

> **Why Ekam?** Most MVI libraries give you a `StateFlow` wrapper and leave you to reinvent concurrency cancellation, process-death restoration, analytics, A/B testing, on-device AI, Gradle convention plugins, and UI tests. **Ekam MVI 1.0** ships the pure Kotlin MVI engine, **15 pluggable platform service ports**, a publishable **BOM + Version Catalog + `build-logic` plugin suite**, an **LLM Agent Context Pack**, and an interactive **4-tab Android showcase app** out of the box.

---

## Highlights

| Pillar | What You Get in Ekam 1.0 |
| :--- | :--- |
| **Pure MVI Core (`:ekam-core`)** | 100% pure Kotlin JVM engine — synchronous `Reducer`, isolated `EffectHandler`, buffered `Channel` one-shot effects, declarative `ConcurrencyPolicy` (`Latest`, `Sequential`, `Drop`, `Concurrent`), `RetryPolicy`, `EventSource` (`WhileSubscribed`), `Loadable<T>`, `PagedState<T>`, `StrictModeValidator`, and `connectChild(...)` store composition. |
| **Two-Tier API** | Use `ekamStore { }` (15 lines) for simple toggles/filters, or full `EkamStore` (`Reducer` + `EffectHandler`) for complex flows — both interoperate seamlessly. |
| **15 Pluggable Platform Ports (`:ekam-platform`)** | Swap Firebase, LaunchDarkly, Statsig, OkHttp, Sentry, Datadog, or Gemini Nano in **one builder block** (`EkamPlatform.build(context) { ... }`) with zero changes to feature stores or Compose UI. |
| **On-Device AI (`EkamOnDeviceAi`)** | First-class private on-device AI interface with `MlKitGeminiNanoOnDeviceAi` (Android AICore API 26+) + automatic deterministic `LocalOnDeviceNlpAi` fallback via `HybridOnDeviceAi` and `OnDeviceAiChildStore`. |
| **A/B Testing & Feature Flags** | Typed `EkamFeatureFlags` + `EkamExperiments` with deterministic FNV-1a sticky bucketing, automatic deduplicated `experiment_exposure` analytics, and live QA variant overrides. |
| **Live Inspector & AI Trace Export** | Built-in `TimeTravelObserver` with state scrubbers, field diffs, live Analytics/Logs/Perf/Crash streams, and **1-click AI-ready JSON trace export** to paste straight into an LLM for debugging. |
| **LLM-First Architecture** | Canonical **3-file feature layout** (`Contract.kt`, `Store.kt`, `Screen.kt`), `AGENTS.md`, `FEATURE_PLAYBOOK.md`, and `ANTI_PATTERNS.md` so AI coding assistants produce clean, consistent PRs on the first try. |
| **3-Layer Testing Pyramid** | **70%** millisecond JVM `StoreTestHarness` · **20%** BDD `EkamComposeRobot` on Robolectric · **10%** Android Studio Journeys (`.journey.xml`). |
| **Single-Version Publishing** | Now-in-Android `build-logic` convention plugins (`ekam.android.feature`, etc.) + `:ekam-bom` + `:ekam-catalog` so consumers upgrade Ekam by bumping **one** version number. |

---

## Quick Start (60 Seconds)

### 1. Consume Ekam in One Line (`build.gradle.kts`)

Using Ekam's published Version Catalog + BOM + Convention Plugins:

```kotlin
// feature/myfeature/build.gradle.kts
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.myfeature"
}
```

Or add the BOM manually in any existing Android project:

```kotlin
dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-platform")
  implementation("com.ekam.mvi:ekam-android")
  testImplementation("com.ekam.mvi:ekam-testing")
}
```

### 2. Tier 1 — Lightweight Store (`ekamStore { }`)

Great for filters, settings, or child widgets with minimal ceremony:

```kotlin
data class FilterState(val roast: String = "All") : EkamState
sealed interface FilterIntent : EkamIntent {
  data class Select(val roast: String) : FilterIntent
}

val filterStore = ekamStore<FilterState, FilterIntent, NoEffect>(
  name = "FilterStore",
  initialState = FilterState(),
  scope = viewModelScope,
) {
  on<FilterIntent.Select> { intent ->
    reduce { copy(roast = intent.roast) }
  }
}
```

### 3. Tier 2 — Full Production MVI Store (3-File Feature Layout)

Every production feature lives in exactly **3 files**: `XContract.kt`, `XStore.kt`, and `XScreen.kt`.

```kotlin
// 1. Contract: Immutable State, User Intents, Commands with ConcurrencyPolicy, One-Shot Effects
object SearchContract {
  data class State(
    val query: String = "",
    val results: Loadable<List<String>> = Loadable.Idle,
  ) : EkamState

  sealed interface Intent : EkamIntent {
    data class QueryChanged(val text: String) : Intent
    data class Loaded(val items: List<String>) : Intent
    data class Failed(val error: EkamError) : Intent
  }

  sealed interface Command : EkamCommand {
    data class Fetch(val query: String) : Command {
      override val key = "search"
      override val concurrency = ConcurrencyPolicy.Latest // Auto-cancels stale typing!
      override val retryPolicy = RetryPolicy(maxAttempts = 2, initialDelayMs = 200)
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowToast(val message: String) : Effect
  }
}
```

```kotlin
// 2. Pure Synchronous Reducer + Isolated EffectHandler
class SearchReducer : Reducer<State, Intent, Command, Effect> {
  override fun reduce(state: State, intent: Intent) = when (intent) {
    is Intent.QueryChanged -> state.copy(query = intent.text, results = Loadable.Loading)
      .withCommand(Command.Fetch(intent.text))
    is Intent.Loaded -> state.copy(results = Loadable.Content(intent.items)).noChange()
    is Intent.Failed -> state.copy(results = Loadable.Error(intent.error))
      .withEffect(Effect.ShowToast(intent.error.message))
  }
}
```

```kotlin
// 3. Lifecycle-Safe Compose Screen
@Composable
fun SearchScreen(store: EkamStore<State, Intent, Command, Effect>) {
  val state by store.collectState()
  store.CollectEffects { effect -> /* Snackbar / Navigation — delivered once! */ }
  // Render pure state, dispatch Intents on user actions
}
```

### 4. Swap Any Vendor Service in One Place (`EkamPlatform`)

```kotlin
val platform = EkamPlatform.build(applicationContext) {
  analytics = FirebaseAnalyticsAdapter()          // swap default analytics
  featureFlags = LaunchDarklyFeatureFlagsAdapter() // swap feature flags
  experiments = StatsigExperimentsAdapter()        // swap A/B testing engine
  crashReporter = CrashlyticsAdapter()             // swap crash reporting
  onDeviceAi = HybridOnDeviceAi()                  // ML Kit Gemini Nano + local fallback
}
```

---

## The 15 Pluggable Platform Ports (`:ekam-platform`)

| # | Port Interface | Default Implementation | Swap Easily With |
| :-: | :--- | :--- | :--- |
| 1 | `EkamAnalytics` | `DefaultEkamAnalytics` + `AnalyticsStoreObserver` | Firebase Analytics, Amplitude, Mixpanel |
| 2 | `EkamHttpClient` | `OkHttpEkamClient` + `LocalDemoEkamHttpClient` | Retrofit, Ktor Client |
| 3 | `EkamCrashReporter` | `DefaultCrashReporter` + `CrashBreadcrumbObserver` | Crashlytics, Sentry, Bugsnag |
| 4 | `EkamPerformanceTracer` | `AndroidPerfettoTracer` + `PerformanceStoreObserver` | Firebase Performance, Datadog RUM |
| 5 | `EkamLogger` | `DefaultEkamLogger` | Timber, Kermit |
| 6 | `EkamAppUpdater` | `DefaultSimulatedAppUpdater` + `AppUpdateChildStore` | Play Core In-App Updates |
| 7 | `EkamAppReviewer` | `DefaultThrottledAppReviewer` (cooldown & caps) | Play Core In-App Review |
| 8 | `EkamOnDeviceAi` | `HybridOnDeviceAi` (`MlKitGeminiNanoOnDeviceAi` + `LocalOnDeviceNlpAi`) | Gemini Nano AICore, MediaPipe, LiteRT |
| 9 | `EkamFeatureFlags` | `DefaultFeatureFlags` (typed + QA overrides) | Firebase Remote Config, LaunchDarkly |
| 10 | `EkamExperiments` | `DefaultEkamExperiments` (FNV-1a sticky + exposure dedup) | Statsig, Optimizely, GrowthBook |
| 11 | `EkamConnectivity` | `AndroidConnectivityMonitor` + offline override | Custom NetworkMonitor |
| 12 | `EkamKeyValueStore` | `DataStoreKeyValueStore` (Jetpack DataStore) | EncryptedSharedPreferences, MMKV |
| 13 | `EkamNavigator` | `ComposeEkamNavigator` + deep links | Navigation 3, Circuit Navigator |
| 14 | `EkamSessionProvider` | `DefaultSessionProvider` + `AuthHeaderNetworkInterceptor` | Firebase Auth, OAuth2 / AppAuth |
| 15 | `EkamWorkScheduler` | `WorkManagerEkamScheduler` (Jetpack WorkManager) | Custom Sync Engine |

---

## Inside the Interactive Showcase App (`:app`)

Run the included Android app to explore Ekam MVI 1.0 live across 4 tabs plus a persistent floating **Trace Pill**:

1. **RoastOps** — A specialty coffee ordering app demonstrating real-world Ekam MVI: `Latest` debounced search, `PagedState` cursor pagination, composable child stores (Filter + In-App Update), A/B-tested Checkout CTA variants (`Control` / `Express` / `Social Proof`), `Drop` double-tap checkout protection, On-Device AI Barista Brew Notes, `WorkManager` receipt sync, and `SavedStateHandle` process-death persistence.
2. **Lab** — An interactive engineering playground with 5 live benches:
   - **Concurrency Bench**: Fire concurrent jobs and watch `Latest`, `Sequential`, `Drop`, and `Concurrent` live.
   - **Process Death Bench**: Save/clear/restore state via `StateSaver` + `SavedStateHandle`.
   - **Child Stores & `WhileSubscribed` Bench**: Compose 2 child stores into a parent store with a lifecycle-aware ticker.
   - **Platform Ports Bench**: Toggle feature flags, force A/B variants, simulate offline mode, toggle guest/authenticated sessions, test HTTP retries, and schedule WorkManager sync.
   - **On-Device AI Bench**: Stream live tokens, summarize text, and classify sentiment privately on-device.
3. **Inspector** — Live Time-Travel debugger with timeline scrubber, field-by-field diffs, Analytics & A/B exposures, Logs & Perf spans, Crash breadcrumbs, and **Copy AI Trace JSON**. Also accessible anywhere via the floating **TRACE** pill.
4. **ADRs** — Searchable in-app viewer for **ADR-001 through ADR-011**, a **Top-5 MVI Benchmark Matrix** (Ekam vs Orbit, Mavericks, MVIKotlin, Circuit, Molecule), and the **LLM Playbook** with 1-click copy.

---

## Project Modules

```text
├── build-logic/            # 6 publishable AGP 9 convention plugins
├── ekam-bom/               # Maven BOM aligning all Ekam artifacts
├── ekam-catalog/           # Publishable Gradle Version Catalog
├── ekam-core/              # Pure Kotlin JVM MVI engine (zero Android deps)
├── ekam-platform/          # 15 pluggable platform ports & defaults
├── ekam-android/           # ViewModel host, SavedStateHandle bridge, Compose bindings
├── ekam-testing/           # StoreTestHarness, TestFakes, BDD EkamComposeRobot
├── feature/
│   ├── roastops/           # Reference e-commerce feature (3-file layout)
│   ├── lab/                # Interactive 5-bench MVI & platform playground
│   ├── inspector/          # Time-travel debugger & AI trace exporter
│   └── adrs/               # In-app ADR-001..011 & benchmark browser
├── app/                    # Thin showcase host + Android Studio Journeys (.journey.xml)
├── AGENTS.md               # Concise LLM ruleset for AI coding agents
└── docs/
    ├── MVI_FRAMEWORK_SPEC.md
    ├── adr/ADR-001..011.md # Complete Architecture Decision Records
    └── llm/                # FEATURE_PLAYBOOK.md & ANTI_PATTERNS.md
```

---

## Try It Locally

### Run Unit & BDD Robot Tests (No Emulator Required)

```bash
# Layer 1 (Pure JVM Core & Platform) + Layer 2 (BDD Compose Robot on Robolectric)
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :app:testDebugUnitTest
```

### Publish All Artifacts to `~/.m2` (Maven Local)

```bash
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-platform:publishToMavenLocal \
  :ekam-android:publishToMavenLocal \
  :ekam-testing:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-catalog:publishToMavenLocal
```

### Run Layer 3 End-to-End Journeys

Open `app/src/journeysTest/roastops_checkout.journey.xml` or `app/src/journeysTest/lab_inspector_flow.journey.xml` in Android Studio and execute with Android Studio Journeys.

---

## Built for Humans and AI Agents

If you use AI coding assistants (Gemini, Claude, Cursor, Copilot) to build features on top of Ekam:
1. Point your agent to [`AGENTS.md`](AGENTS.md) and [`docs/llm/FEATURE_PLAYBOOK.md`](docs/llm/FEATURE_PLAYBOOK.md).
2. Follow the **3-file feature rule** (`Contract.kt`, `Store.kt`, `Screen.kt`).
3. If a bug appears in runtime QA, tap the floating **TRACE** pill → **Copy AI Trace JSON**, paste it into your LLM, and let it see the exact intent sequence, state diff, command outcomes, and crash breadcrumbs.

---

## Documentation Index

- [`AGENTS.md`](AGENTS.md) — Token-efficient AI agent rulebook
- [`docs/MVI_FRAMEWORK_SPEC.md`](docs/MVI_FRAMEWORK_SPEC.md) — Complete framework architecture specification
- [`docs/llm/FEATURE_PLAYBOOK.md`](docs/llm/FEATURE_PLAYBOOK.md) — Copy-paste 3-file Golden Feature Template
- [`docs/llm/ANTI_PATTERNS.md`](docs/llm/ANTI_PATTERNS.md) — Top 10 MVI anti-patterns & fixes
- [`docs/adr/`](docs/adr/) — Architecture Decision Records (`ADR-001` through `ADR-011`)
