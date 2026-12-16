<div align="center">
  <img src="docs/assets/ekam-logo.svg" alt="Ekam MVI Logo" width="120" height="120" />
  <h1>Ekam MVI 1.0</h1>
  <p><strong>One State. One Truth. Zero Boilerplate.</strong></p>
  <p>
    A modular, Kotlin-Flows-powered, <strong>LLM-first Android MVI framework</strong> for Jetpack Compose — shipping a pure-JVM MVI engine, 15 pluggable platform ports, Gradle convention plugins + BOM, a 3-layer test kit, and an interactive 4-tab showcase app.
  </p>

  <p>
    <a href="https://nagasubscribe-collab.github.io/Ekam/"><img src="https://img.shields.io/badge/Docs-GitHub%20Pages-4F46E5?style=for-the-badge&logo=githubpages&logoColor=white" alt="Live Documentation" /></a>
    <a href="https://github.com/nagasubscribe-collab?tab=packages"><img src="https://img.shields.io/badge/GitHub%20Packages-1.0.0-6750A4?style=for-the-badge&logo=github&logoColor=white" alt="GitHub Packages 1.0.0" /></a>
    <img src="https://img.shields.io/badge/Kotlin-Coroutines%20%26%20Flows-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin Coroutines & Flows" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose Material 3" />
    <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 24+" />
    <img src="https://img.shields.io/badge/Tests-Store%20%2B%20BDD%20Robot%20%2B%20Journeys-0F9D58?style=for-the-badge" alt="3-Layer Tests" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue?style=for-the-badge" alt="Apache 2.0 License" /></a>
  </p>

  <p>
    <a href="#architecture-at-a-glance">Architecture</a> &bull;
    <a href="#how-ekam-compares">Comparison</a> &bull;
    <a href="#60-second-quick-start">Quick Start</a> &bull;
    <a href="#3-layer-testing-pyramid">Testing</a> &bull;
    <a href="#15-pluggable-platform-ports">Platform Ports</a> &bull;
    <a href="#interactive-showcase-app">Showcase App</a> &bull;
    <a href="#llm-first-workflow-claude-code-antigravity-opencode-vs-code--cursor">AI Tools</a> &bull;
    <a href="#roadmap">Roadmap</a> &bull;
    <a href="#collaborating--contributing">Contributing</a>
  </p>
</div>

---

*Ekam* (Sanskrit: **एकम्** — *"The One / Singular Truth"*) was built because most Android MVI libraries give you a `StateFlow` wrapper and leave you to reinvent concurrency cancellation, process-death restoration, analytics, A/B testing, on-device AI, Gradle plugins, and UI tests. **Ekam MVI 1.0** gives you a razor-sharp pure-Kotlin MVI core paired with a vendor-agnostic Android production kit — engineered for both **human teams** and **AI coding assistants**.

## Architecture at a Glance

Ekam runs on **Kotlin Coroutines & Flows** end-to-end (`StateFlow` for state, buffered `Channel.receiveAsFlow()` for one-shot effects, lifecycle-aware `Flow` `EventSource`s, and streaming `Flow<OnDeviceStreamChunk>` for on-device AI) with a strict Elm/Mobius unidirectional loop:

```mermaid
flowchart LR
    UI["Compose Screen<br/>collectState() / CollectEffects"]
    ES["EventSource&lt;Intent&gt;<br/>Flow (WhileSubscribed)"]
    RED["Pure Sync Reducer<br/>(State, Intent) &rarr; Transition"]
    STATE["StateFlow&lt;State&gt;<br/>+ StateSaver (Process Death)"]
    EFF["Buffered Channel&lt;Effect&gt;<br/>receiveAsFlow() (Delivered Once)"]
    CONC["Command Runner<br/>Latest | Sequential | Drop | Concurrent<br/>+ RetryPolicy"]
    EH["EffectHandler<br/>(IO / EkamPlatform Ports)"]
    OBS["Read-Only StoreObservers<br/>Time-Travel · Analytics · Perf · Crash"]

    UI -- "dispatch(Intent)" --> RED
    ES -- "emit Intent" --> RED
    RED --> STATE
    RED --> EFF
    RED -- "EkamCommand" --> CONC
    STATE -. "recompose" .-> UI
    EFF -. "repeatOnLifecycle" .-> UI
    CONC --> EH
    EH -- "result / onError Intent" --> RED
    RED -. "audit hook" .-> OBS
```

### Why Engineers Switch to Ekam

- **Two-Tier Progressive API** — Start with a 10-line `ekamStore { }` DSL for simple toggles/filters; scale seamlessly to a full `EkamStore` (`Reducer` + `EffectHandler`) for complex async workflows.
- **Declarative Concurrency (`ConcurrencyPolicy`)** — Declare `Latest` (search), `Drop` (double-tap checkout / pagination), `Sequential` (FIFO cart updates), or `Concurrent` directly on `EkamCommand` — zero manual `Job?` or `AtomicBoolean` juggling.
- **Zero Impossible States** — Built-in `Loadable<T>` (with stale-while-revalidate `previous`) and `PagedState<T>` eliminate `isLoading && error != null` bugs.
- **Vendor Independence (`EkamPlatform`)** — Swap Firebase, LaunchDarkly, Statsig, Sentry, Datadog, OkHttp, or Gemini Nano in **one builder block** without touching feature code.
- **In-App Time-Travel & AI Trace Export** — Scrub state history with side effects paused, inspect field diffs + analytics/perf/crash streams, and copy **AI-ready JSON traces** in one tap.

---

## How Ekam Compares

An honest look at how **Ekam MVI 1.0** compares to the top 5 Kotlin/Android MVI frameworks (also browsable live inside the showcase app's **ADRs** tab):

| Capability | Orbit MVI | Mavericks | MVIKotlin | Mobius | FlowMVI | **Ekam MVI 1.0** |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Pure Sync Reducer** | No (DSL) | Partial | Yes | Yes | Plugin | **Yes + Simple DSL** |
| **Per-Key Concurrency (4 modes)** | Manual | Partial | Manual | Manual | Manual | **First-Class (`Latest`/`Seq`/`Drop`/`Concurrent`)** |
| **`EventSource` + `WhileSubscribed`** | Yes | Yes | Yes | Yes | Yes | **First-Class** |
| **`Loadable<T>` & `PagedState<T>`** | No | `Async<T>` | No | No | No | **Both Built-In** |
| **Process-Death Persistence** | Partial | `@Persist` | Manual | Manual | Plugin | **R8-Safe `StateSaver`** |
| **Time-Travel + AI Trace JSON** | No | No | IDE Only | No | Plugin | **In-App Scrubber + AI JSON** |
| **Debug Immutability Guard** | No | Yes | No | No | Partial | **`StrictModeValidator`** |
| **15 Pluggable Platform Ports** | No | No | No | No | No | **Built-In Kit** |
| **On-Device AI + A/B Testing** | No | No | No | No | No | **Built-In Ports** |
| **LLM Context Pack + 3-Layer Tests** | No | No | No | No | No | **Built-In (`AGENTS.md` + Robot + Journeys)** |
| **Kotlin Multiplatform (iOS / Web)** | Yes | Android | Yes | JVM | Yes | **Pure-JVM Core (KMP Targets on Roadmap)** |

> **When should you pick another library?**  
> If you need **Kotlin Multiplatform iOS/Web/JS targets shipping today**, look at **Orbit MVI**, **FlowMVI**, or **MVIKotlin**. Ekam 1.0 keeps `:ekam-core` 100% pure Kotlin JVM (zero Android imports, KMP-ready) while going deep on **production Android + Jetpack Compose** ergonomics, platform ports, and LLM-first workflows.

---

## 60-Second Quick Start

### 1. Add Ekam `1.0.0` from GitHub Packages

All 6 artifacts (`ekam-core`, `ekam-platform`, `ekam-android`, `ekam-testing`, `ekam-bom`, `ekam-catalog`) are published to **GitHub Packages** (`1.0.0`). Add your GitHub username and a Personal Access Token (classic, `read:packages` scope) to `~/.gradle/gradle.properties` (or `GITHUB_ACTOR` / `GITHUB_TOKEN` env vars):

```properties
# ~/.gradle/gradle.properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.key=ghp_YOUR_READ_PACKAGES_TOKEN
```

Register the repository in `settings.gradle.kts`:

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

Then import the BOM in your module's `build.gradle.kts`:

```kotlin
dependencies {
  implementation(platform("com.ekam.mvi:ekam-bom:1.0.0"))
  implementation("com.ekam.mvi:ekam-core")
  implementation("com.ekam.mvi:ekam-platform")
  implementation("com.ekam.mvi:ekam-android")
  testImplementation("com.ekam.mvi:ekam-testing")
}
```

<details>
<summary><strong>Or consume via Published Version Catalog (<code>ekam-catalog:1.0.0</code>) or 1-Line Feature Convention Plugin</strong></summary>

In `settings.gradle.kts` inside `dependencyResolutionManagement`:

```kotlin
versionCatalogs {
  create("ekam") {
    from("com.ekam.mvi:ekam-catalog:1.0.0")
  }
}
```

And in any module's `build.gradle.kts`:

```kotlin
dependencies {
  implementation(platform(ekam.ekam.bom))
  implementation(ekam.ekam.core)
  implementation(ekam.ekam.platform)
  implementation(ekam.ekam.android)
  testImplementation(ekam.ekam.testing)
}
```

Or inside this multi-module repo using `build-logic`:

```kotlin
// feature/search/build.gradle.kts
plugins {
  id("ekam.android.feature")
}

android {
  namespace = "com.myapp.feature.search"
}
```

</details>

### 2. Tier 1 — Lightweight Store (`ekamStore { }`)

For filters, toggles, forms, or child widgets — zero Command ceremony, yet it still gets Time-Travel, `StrictMode`, and `StateSaver` for free:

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

### 3. Tier 2 — Full Production Feature (3-File Layout)

Every complex feature follows the exact **3-file convention**: `SearchContract.kt`, `SearchStore.kt`, and `SearchScreen.kt`.

```kotlin
// 1. SearchContract.kt — Single source of truth for humans & LLMs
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
      override val concurrencyKey = "search"
      override val concurrencyPolicy = ConcurrencyPolicy.Latest // Auto-cancels stale typing!
      override val retryPolicy = RetryPolicy(maxAttempts = 2, initialDelayMs = 200L)
    }
  }

  sealed interface Effect : EkamEffect {
    data class ShowToast(val message: String) : Effect
  }
}
```

```kotlin
// 2. SearchStore.kt — Pure synchronous Reducer + isolated EffectHandler
class SearchReducer : Reducer<State, Intent, Command, Effect> {
  override fun reduce(state: State, intent: Intent): Transition<State, Command, Effect> =
    when (intent) {
      is Intent.QueryChanged -> state.copy(
        query = intent.text,
        results = state.results.toLoading(), // Preserves previous results during refresh
      ).withCommand(Command.Fetch(intent.text))

      is Intent.Loaded -> state.copy(
        results = Loadable.Success(intent.items),
      ).noChange()

      is Intent.Failed -> state.copy(
        results = state.results.toFailure(intent.error),
      ).withEffect(Effect.ShowToast(intent.error.message))
    }
}
```

```kotlin
// 3. SearchScreen.kt — Lifecycle-safe Compose bindings
@Composable
fun SearchScreen(store: EkamStore<State, Intent, Command, Effect>) {
  val state by store.collectState() // Lifecycle-aware StateFlow collection
  store.CollectEffects { effect ->  // Delivered once via repeatOnLifecycle(STARTED)
    if (effect is Effect.ShowToast) { /* show snackbar */ }
  }

  RenderLoadable(
    loadable = state.results,
    onLoading = { previous -> /* shimmer or keep showing previous */ },
    onFailure = { error, _ -> /* retry card */ },
    onSuccess = { items -> /* render list */ },
  )
}
```

### 4. Swap Any Vendor Service in One Builder Block (`EkamPlatform`)

```kotlin
val platform = EkamPlatform.build(applicationContext) {
  analytics = FirebaseAnalyticsAdapter()           // Swap analytics
  featureFlags = LaunchDarklyFeatureFlagsAdapter() // Swap feature flags
  experiments = StatsigExperimentsAdapter()        // Swap A/B testing
  crashReporter = CrashlyticsAdapter()             // Swap crash reporting
  onDeviceAi = HybridOnDeviceAi()                  // ML Kit Gemini Nano + local fallback
}
```

---

## 3-Layer Testing Pyramid

Ekam ships a dedicated `:ekam-testing` module designed around a fast, flake-free **70 / 20 / 10** testing pyramid (see [`ADR-011`](docs/adr/ADR-011.md)):

| Layer | Share | Tooling | Speed | What It Verifies |
| :--- | :-: | :--- | :-: | :--- |
| **Layer 1 — Store & Logic** | **70%** | `StoreTestHarness` (`store.test { }`), `TestClock`, `TestEkamDispatchers` | ~5 ms | Pure reducers, `Latest`/`Drop`/`Sequential` races, `RetryPolicy`, `onError`, platform fakes |
| **Layer 2 — BDD Compose UI** | **20%** | `EkamComposeRobot` (`given / whenUser / thenVerify`) on Robolectric | ~1–2 s | Real Compose layout, `testTag` semantics, navigation, and A/B UI variants — **no emulator required** |
| **Layer 3 — End-to-End** | **10%** | Android Studio Journeys (`.journey.xml`) | Device/CI | Critical user paths across real OS networking, WorkManager, and process lifecycle |

#### Layer 1 — Virtual-Time Store Testing (`StoreTestHarness`)

```kotlin
@Test
fun `typing rapidly cancels stale searches and emits only latest results`() = runTest {
  searchStore.test(this) {
    send(Intent.QueryChanged("eth"))
    advanceTimeBy(50)
    send(Intent.QueryChanged("ethiopia"))
    advanceUntilIdle()

    assertState { it.results.dataOrNull() == listOf("Yirgacheffe Kochere") }
    assertNoEffects()
  }
}
```

#### Layer 2 — Living-Spec BDD Compose UI Testing (`EkamComposeRobot`)

```kotlin
@Test
fun `customer adds Ethiopian light roast to cart and completes A-B checkout`() {
  EkamShowcaseRobot(composeRule)
    .given("RoastOps catalog loads with specialty beans") { verifyCatalogLoaded() }
    .whenUser("User opens Yirgacheffe, adds to cart, and submits checkout") {
      openBean("eth-yirg")
      addToCartAndOpenCart()
      placeOrderAndVerifyReceipt()
    }
    .thenVerify("Order receipt and floating Trace Pill are visible") {
      assertTagVisible("roastops_receipt_order_id")
      assertTagVisible("floating_trace_pill")
    }
}
```

---

## 15 Pluggable Platform Ports

Every feature screen depends **only** on thin interfaces in `:ekam-platform` — never on vendor SDKs directly. Working local/Android defaults ship out of the box so apps run immediately without API keys.

<details>
<summary><strong>View all 15 Platform Ports, Built-In Defaults, and Drop-In Vendor Swaps</strong></summary>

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

</details>

---

## Interactive Showcase App

<p align="center">
  <img src="app/src/main/res/drawable/img_roastops_hero_1797094340676.jpg" alt="RoastOps Showcase Hero Banner" width="720" />
</p>

Launch `:app` to explore **Ekam MVI 1.0** live across 4 tabs plus a persistent floating **TRACE** pill:

1. **RoastOps** — A production-style specialty coffee storefront featuring `Latest` debounced search, `PagedState` cursor pagination, composable child stores (Filter + In-App Update), A/B-tested Checkout CTA variants (`Control` / `Express` / `Social Proof`), `Drop` double-tap checkout protection, On-Device AI Barista Brew Notes, `WorkManager` receipt sync, and `SavedStateHandle` process-death recovery.
2. **Lab** — 5 live interactive engineering benches:
   - **Concurrency Bench**: Fire concurrent jobs and watch `Latest`, `Sequential`, `Drop`, and `Concurrent` live.
   - **Process Death Bench**: Save, clear, and restore state via `StateSaver` + `SavedStateHandle`.
   - **Child Stores & `WhileSubscribed`**: Compose child stores with a lifecycle-aware reactive ticker.
   - **Platform Ports Bench**: Toggle feature flags, force A/B variants, simulate offline mode, switch guest/auth sessions, test HTTP retries, and schedule WorkManager sync.
   - **On-Device AI Bench**: Stream live tokens, summarize text, and classify sentiment privately on-device.
3. **Inspector** — Live Time-Travel debugger with timeline scrubber, field-by-field diffs, Analytics & A/B exposures, Logs & Perf spans, Crash breadcrumbs, and **1-click Copy AI Trace JSON**.
4. **ADRs** — Searchable in-app viewer for **ADR-001 through ADR-011**, the **Top-5 MVI Benchmark Matrix**, and the **LLM Playbook** with 1-click copy.

---

---

## Ekam Studio — Runtime Developer Tooling

Ekam includes an opt-in runtime tooling bridge and a standalone Compose Desktop inspector. The tooling is additive: `:ekam-core` does not depend on desktop UI or IDE SDKs, and the host application explicitly opts into recording and snapshot capture.

### Current desktop capabilities

- **Live event timeline and event detail inspector** for runtime tooling events received over a local loopback connection, with selectable rows and full pretty-printed JSON payloads.
- **Store explorer** and store-scoped views derived from observed store identifiers.
- **Command monitor** for command lifecycle events.
- **Structured state snapshots** through the opt-in `ToolingSnapshotObserver` and host-owned `ToolingSnapshotProvider`.
- **Read-only time travel** in the State Inspector: browse retained snapshots with a timeline slider and inspect schema version, capture time, transition index, session/store identity, and allowlisted scalar fields.
- **Copy events** as newline-delimited JSON for local debugging and issue reports.

### Runtime safety and retention

- The host explicitly starts the tooling server; it binds to loopback only and streams outbound observations.
- Snapshot capture requires a non-empty field allowlist. Hosts choose which state fields to expose and which to mask; optional text redaction is defense in depth.
- The desktop retains decoded scalar snapshots in memory only (up to 200 snapshots / 1,000,000 retained characters; each incoming frame is capped at 65,536 characters) and clears history on reconnect.
- Studio is passive and read-only: it cannot dispatch intents, execute commands, invoke reducers, replay history, or restore historical state into the running app.
- The tooling stream is for debug/developer use. Do not enable it by default in production or include sensitive fields in the provider.

### Run the desktop inspector

From the repository root:

```bash
./gradlew :studio:desktop:run
```

Start the host application's opt-in `LoopbackToolingServer`, then connect Studio to the configured local port. See the [Ekam Studio overview](docs/tooling/EKAM_STUDIO.md), [desktop app guide](docs/tooling/EKAM_STUDIO_DESKTOP_MVP.md), [loopback transport](docs/tooling/LOOPBACK_TRANSPORT.md), [snapshot bridge](docs/tooling/STATE_SNAPSHOT_BRIDGE.md), and [read-only time-travel guide](docs/tooling/READ_ONLY_TIME_TRAVEL.md).

## LLM-First Workflow (Claude Code, Antigravity, OpenCode, VS Code & Cursor)

Ekam ships auto-discovered AI instruction files and prompt templates so your favorite AI coding tool produces clean, compile-safe PRs on the first attempt:

- **Instant LLM Context Packs (for any app using Ekam):**
  - [`llms-full.txt`](https://nagasubscribe-collab.github.io/Ekam/llms-full.txt) — Single self-contained context file (API surface, hardened concurrency/retry/401 rules, 3-file template, DI recipes, 15 Platform Ports, tests & anti-patterns) ready to paste or `@`-reference in any AI tool
  - [`llms.txt`](https://nagasubscribe-collab.github.io/Ekam/llms.txt) — Compact `llmstxt.org` documentation index
- **Claude Code / OpenCode**: Auto-loads [`CLAUDE.md`](CLAUDE.md) and [`AGENTS.md`](AGENTS.md)
- **Google Antigravity / Cursor / Cline**: Auto-loads [`AGENTS.md`](AGENTS.md)
- **VS Code GitHub Copilot**: Auto-loads [`.github/copilot-instructions.md`](.github/copilot-instructions.md)
- **Full Tool Setup & Prompt Templates**: See [`docs/ai-tools/AI_CODING_TOOLS_GUIDE.md`](docs/ai-tools/AI_CODING_TOOLS_GUIDE.md)

**Debug runtime bugs in seconds** — Tap the floating **TRACE** pill → **Copy AI Trace JSON**, then paste into your AI tool:

```json
{
  "store": "RoastOpsStore",
  "entries": [
    {
      "index": 12,
      "intent": "SubmitCheckout",
      "commands": [{ "name": "SubmitOrder", "policy": "Drop", "status": "Executed" }],
      "diff": { "isSubmittingOrder": "false -> true" }
    }
  ]
}
```

---

## Project Modules & Try It Locally

<details>
<summary><strong>Explore the 12-Module Repository Layout</strong></summary>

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
├── AGENTS.md               # Concise LLM ruleset (Antigravity, OpenCode, Cursor, Gemini)
├── CLAUDE.md               # Auto-loaded workspace guide for Claude Code
├── .github/
│   ├── copilot-instructions.md             # Auto-loaded rules for VS Code GitHub Copilot
│   └── workflows/
│       ├── pages.yml                       # Automated GitHub Pages deployment for /docs
│       └── publish-github-packages.yml     # Automated test + signed GitHub Packages release
└── docs/                   # Ready-to-publish GitHub Pages docs site (Docsify + Mermaid)
    ├── index.html          # Searchable docs site with dark mode & copy-code
    ├── getting-started.md  # 5-minute quick start
    ├── tutorials/          # 8 step-by-step tutorials, including DI and static-analysis
    ├── ai-tools/           # AI_CODING_TOOLS_GUIDE.md (Claude Code, Antigravity, OpenCode, VS Code)
    ├── adr/ADR-001..011.md # Complete Architecture Decision Records
    └── llm/                # FEATURE_PLAYBOOK.md & ANTI_PATTERNS.md
```

</details>

```bash
# 1. Run Layer 1 (Core, Platform, Android Host & Testing Kit) + Layer 2 (BDD Compose Robot on Robolectric)
./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest :app:testDebugUnitTest

# 2. Publish all 6 library, BOM, and Version Catalog artifacts to Maven Local (~/.m2)
./gradlew \
  :ekam-core:publishToMavenLocal \
  :ekam-platform:publishToMavenLocal \
  :ekam-android:publishToMavenLocal \
  :ekam-testing:publishToMavenLocal \
  :ekam-bom:publishToMavenLocal \
  :ekam-catalog:publishToMavenLocal
```

For **Layer 3 End-to-End Journeys**, open `app/src/journeysTest/roastops_checkout.journey.xml` or `app/src/journeysTest/lab_inspector_flow.journey.xml` in Android Studio and run via **Android Studio Journeys**.

---

## Documentation Site (GitHub Pages) & Tutorials

Browse the interactive documentation live at **[nagasubscribe-collab.github.io/Ekam](https://nagasubscribe-collab.github.io/Ekam/)** (search, dark mode, Kotlin syntax highlighting, copy-code, and Mermaid diagrams, auto-deployed from `/docs` via [`.github/workflows/pages.yml`](.github/workflows/pages.yml)):

- [**Docs Home**](docs/README.md) · [**Core Concepts (Beginners)**](docs/core-concepts.md) · [**5-Minute Getting Started**](docs/getting-started.md) · [**FAQ (In-Depth Q&A)**](docs/faq.md)
- [**LLM Context Pack (`llms-full.txt`)**](docs/llms-full.txt) · [**LLM Index (`llms.txt`)**](docs/llms.txt)
- [**Ekam Fundamentals — Start Here**](docs/fundamentals/README.md) — A beginner path covering the Store, MVI event loop, immutable state, reducers, commands, effects, and Compose lifecycle.
- [Fundamentals 1: The Ekam Mental Model](docs/fundamentals/01-mental-model.md) · [2: State, Intent & Reducer](docs/fundamentals/02-state-intent-reducer.md) · [3: Commands & Effects](docs/fundamentals/03-commands-and-effects.md) · [4: Compose & Lifecycle](docs/fundamentals/04-compose-and-lifecycle.md)
- [**Tutorial 1: Build Your First Feature**](docs/tutorials/01-first-feature.md) — Tier 1 `ekamStore { }`, Tier 2 3-file layout, `Loadable<T>`, `PagedState<T>`
- [**Tutorial 2: Flows, Concurrency & Child Stores**](docs/tutorials/02-concurrency-and-flows.md) — `Latest`, `Sequential`, `Drop`, `Concurrent`, `EventSource`, `connectChild`
- [**Tutorial 3: Process Death & Time-Travel**](docs/tutorials/03-process-death-and-debugging.md) — `StateSaver`, `StrictModeValidator`, AI Trace JSON
- [**Tutorial 4: 3-Layer Testing Pyramid**](docs/tutorials/04-testing-pyramid.md) — `StoreTestHarness`, BDD `EkamComposeRobot`, Android Studio Journeys
- [**Tutorial 5: Customizing All 15 Platform Ports**](docs/tutorials/05-customizing-platform-ports.md) — Drop-in recipes for Firebase, LaunchDarkly, Statsig, Ktor, Sentry, Play Core & Gemini Nano
- [**Tutorial 6: Gradle Plugins, BOM & Catalog**](docs/tutorials/06-gradle-bom-and-publishing.md) — Multi-module setup & single-version upgrades
- [**Tutorial 7: Dependency Injection (Hilt, Koin & Manual DI)**](docs/tutorials/07-dependency-injection.md) — Wire `EkamPlatform` & `EkamViewModel` with Hilt, Koin, or Manual DI
- [**Tutorial 8: Detekt, Android Lint & Architecture Rules**](docs/tutorials/08-static-analysis-and-architecture.md) — Enforce immutable state and vendor-import boundaries
- [**Hilt Integration Reference**](docs/integrations/hilt.md) · [**Detekt & Android Lint Reference**](docs/integrations/static-analysis.md)
- [**AI Coding Tools Guide**](docs/ai-tools/AI_CODING_TOOLS_GUIDE.md) — Setup & prompts for Claude Code, Antigravity, OpenCode, VS Code, Cursor & Android Studio
- [`AGENTS.md`](AGENTS.md) · [`CLAUDE.md`](CLAUDE.md) · [`docs/MVI_FRAMEWORK_SPEC.md`](docs/MVI_FRAMEWORK_SPEC.md) · [`docs/llm/FEATURE_PLAYBOOK.md`](docs/llm/FEATURE_PLAYBOOK.md) · [`docs/llm/ANTI_PATTERNS.md`](docs/llm/ANTI_PATTERNS.md)

<details>
<summary><strong>Browse All 11 Architecture Decision Records (ADR-001 – ADR-011)</strong></summary>

| ADR | Decision |
| :--- | :--- |
| [`ADR-001`](docs/adr/ADR-001.md) | Pure Synchronous Reducer + Isolated `EffectHandler` + Read-Only `StoreObserver`s |
| [`ADR-002`](docs/adr/ADR-002.md) | One-Shot UI Events via Buffered `Channel` + `repeatOnLifecycle(STARTED)` |
| [`ADR-003`](docs/adr/ADR-003.md) | Declarative Per-Key `ConcurrencyPolicy` (`Latest`, `Sequential`, `Drop`, `Concurrent`) |
| [`ADR-004`](docs/adr/ADR-004.md) | Explicit, R8-Safe Process-Death Persistence via `StateSaver` + `SavedStateHandle` |
| [`ADR-005`](docs/adr/ADR-005.md) | Bounded Time-Travel Debugger & AI-Ready JSON Trace Export |
| [`ADR-006`](docs/adr/ADR-006.md) | Composable Child Stores (`connectChild`) & Virtual-Time `StoreTestHarness` |
| [`ADR-007`](docs/adr/ADR-007.md) | 15 Pluggable Vendor-Neutral Platform Ports (`EkamPlatform`) |
| [`ADR-008`](docs/adr/ADR-008.md) | Top-5 MVI Benchmark & Production Gap Closures (`EventSource`, `Loadable`, `PagedState`, `ekamStore`) |
| [`ADR-009`](docs/adr/ADR-009.md) | `build-logic` AGP 9 Convention Plugins, `:ekam-bom`, and `:ekam-catalog` |
| [`ADR-010`](docs/adr/ADR-010.md) | LLM-First Framework Design & AI Agent Context Pack |
| [`ADR-011`](docs/adr/ADR-011.md) | 3-Layer Android Testing Pyramid (Store + BDD Robot + Android Studio Journeys) |

</details>

---

## Roadmap

### Delivered in the current development branch

- [x] **Core-engine concurrency guarantees** — explicit `Latest` cancellation propagation and `Sequential` FIFO/close semantics, with regression coverage for cancellation and queued-work cleanup.

- [x] **Core transition failure isolation** — persistence callback exceptions are reported through `StoreObserver.onStatePersistenceError` without interrupting committed state transitions, observers, effects, or command scheduling.
- [x] **Versioned and bounded process-death restoration** — `StateSaver` schema versions and migrations, legacy version-1 compatibility, safe fallback on restore errors, primitive payload validation, and a configurable 32 KiB default budget with regression tests.

- [x] **Ekam Studio desktop inspector MVP** — standalone Compose Desktop app with live event timeline, store explorer, command monitor, and local NDJSON event transport.
- [x] **Opt-in runtime snapshot bridge** — host-owned snapshot provider, explicit field allowlisting and masking, bounded payloads, and loopback-only outbound transport.
- [x] **Read-only state time travel in Studio** — bounded in-memory snapshot history, timeline navigation, schema/capture metadata, and allowlisted scalar-field inspection. Historical state cannot be restored or applied to the running store.
- [x] **Searchable, filterable Studio event timeline** — case-insensitive event/payload search and an independent event-kind filter combine with store and panel filters; copy exports the currently filtered result set.
- [x] **Studio documentation and publishing integration** — README/docs navigation, runtime and desktop guides, transport/snapshot/time-travel references, LLM documentation index, and GitHub Pages pre-deployment checks.
- [x] **GitHub Packages Publishing** (`com.ekam.mvi:ekam-*` `1.0.0` with BOM, Version Catalog, sources/Javadoc, and GPG signing)

### Planned

- [x] **Studio hardening and usability** — bounded automatic reconnect with exponential backoff, visible connection diagnostics, independent event-kind filtering, and automated loopback-session integration coverage.
- [x] **Studio event detail inspector** — select timeline or command events to inspect the complete structured JSON frame without enabling runtime actions.
- [x] **Studio state snapshot diff** — compare adjacent retained snapshots and inspect added, removed, and changed allowlisted fields without mutating live state.
- [x] **Studio reconnect lifecycle coverage** — verify manual cancellation during backoff, bounded retry exhaustion, and active-client closure on runtime shutdown.
- [ ] **Studio transition-to-command correlation** — relate transition events to command lifecycle events.
- [ ] **Studio slow-client stress coverage** — exercise bounded per-client queue saturation under a deliberately slow reader.
- [x] **Optional Studio dependency guard** — CI recursively checks standard consumer project-dependency graphs and fails if they pull in the inspector runtime or desktop UI.
- [ ] **Optional `:ekam-hilt` Module** — singleton bindings for all resolved ports plus `StoreObserver` and `EkamNetworkInterceptor` set multibindings, including a Hilt component test, are proposed in [PR #50](https://github.com/nagasubscribe-collab/Ekam/pull/50).
- [ ] **Kotlin Multiplatform (`iosMain` / `desktopMain`)** for `:ekam-core` and `:ekam-testing` (currently 100% pure Kotlin JVM).
- [ ] **Android Lint / Detekt Rule Pack** — custom immutable-state rules, Gradle integration, vendor-import boundaries, CI, and positive/negative lint fixtures are proposed in [PR #51](https://github.com/nagasubscribe-collab/Ekam/pull/51).
- [ ] **Ready-Made Adapter Artifacts** (`ekam-adapter-firebase`, `ekam-adapter-launchdarkly`, `ekam-adapter-sentry`) with isolated vendor SDK dependencies and adapter tests.
- [ ] **Maven Central Publishing** for `com.ekam.mvi:ekam-*`, including Central Portal bundle validation, signing, and release automation.

> Ekam 1.2 work is being proposed as stacked, independently reviewable pull requests. The Hilt and architecture-boundary changes above are not merged; remaining integrations and publishing work must be completed before the milestone is considered delivered. GitHub Pages publishes from the deployment branch after merge and deployment.

---

## Collaborating & Contributing

We'd love to build the future of **Ekam MVI** together with awesome Android & Kotlin developers! Whether you want to ship a new feature, build an adapter, improve tutorials, or share architectural feedback, every contribution is welcome:

- **Great Ways to Contribute:**
  - Build opt-in adapters (`:ekam-hilt`, Firebase, LaunchDarkly, Statsig, Sentry, Ktor, MediaPipe)
  - Help bring `:ekam-core` and `:ekam-testing` to **Kotlin Multiplatform**
  - Expand the interactive **RoastOps** / **Lab** showcase, add Android Lint rules, or improve the GitHub Pages tutorials
- **How to Submit a PR:**
  1. Fork the repository and create a feature branch (`feat/my-improvement` or `fix/my-bugfix`).
  2. Follow [`AGENTS.md`](AGENTS.md) and keep the 3-file feature convention intact.
  3. Verify locally before opening a PR:
     ```bash
     ./gradlew :ekam-core:test :ekam-platform:testDebugUnitTest :ekam-android:testDebugUnitTest :ekam-testing:testDebugUnitTest :app:testDebugUnitTest
     ```
  4. Open a Pull Request describing the motivation, changes, and test coverage.

### Found a Bug or Have an Idea? Open a GitHub Issue!

If you spot a bug, edge case, documentation gap, or have a feature request, please **open a GitHub Issue** in the **Issues** tab:

- **Bug Reports:** Include steps to reproduce, expected vs. actual behavior, Android/Gradle version, and (if reproducible in the app) tap the floating **TRACE** pill → **Copy AI Trace JSON** and paste it into the issue for instant diagnosis.
- **Feature Requests & Discussions:** Share your real-world Android use case or architectural idea—we read and discuss every issue!

---

## License

```text
Copyright 2026 Ekam MVI Contributors

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    https://www.apache.org/licenses/LICENSE-2.0
```

See the full [`LICENSE`](LICENSE) file for details.


