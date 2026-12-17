> **Version note:** This FAQ is a legacy prototype reference. For the unreleased 1.0 redesign, use the [Ekam 1.0 guide](ekam-1.0.md), [1.0 tutorials](tutorials/01-first-feature.md), and [production acceptance matrix](architecture/EKAM_1_0_ACCEPTANCE_MATRIX.md). Do not copy prototype command/reducer examples into 1.0 code.

# Frequently Asked Questions (FAQ)

Everything Android developers, tech leads, and AI coding agents commonly ask about adopting, hardening, testing, and scaling **Ekam MVI 1.0**.

---

## 1. Fundamentals & Getting Started

### What is an Ekam `Store`, and how is it different from a `ViewModel`?
A **Store** (`EkamStore`) is the pure-Kotlin state machine that holds your screen's single immutable `StateFlow`, processes user actions (`Intent`), runs async work (`Command`), and emits one-shot events (`Effect`).
A **`ViewModel`** (`EkamViewModel`) is simply the Android lifecycle wrapper that keeps the Store alive across screen rotations, bridges `SavedStateHandle` for process death, and calls `store.close()` in `onCleared()`.
For a beginner-friendly walkthrough with diagrams and analogies, see **[Core Concepts](core-concepts.md)**.

### When should I use a Store vs. Compose `remember`?
- **Use Compose `remember` / `rememberSaveable`** for purely ephemeral, view-local UI state that business logic never cares about (e.g., whether a dropdown menu is expanded, current scroll offset, password visibility toggle).
- **Use Tier-1 `ekamStore { }`** for lightweight shared/reusable UI state (filters, chips, tabs, steppers, reusable child widgets) where you want Time-Travel, `StrictMode`, and `StateSaver` without writing `Command`s or an `EffectHandler`.
- **Use Tier-2 `EkamStore` (`Contract` + `Store` + `Screen`)** for any screen with network/DB calls, concurrency races (search, double-tap submit, pagination), A/B experiments, analytics, background sync, or process-death draft recovery.

### Can I adopt Ekam incrementally inside an existing MVVM app?
**Yes — screen by screen.** Because `EkamViewModel` is a standard AndroidX `ViewModel` and exposes a regular `StateFlow<S>` (`store.state`), you can introduce Ekam on a single new feature or refactor one complex screen at a time without rewriting your existing screens, navigation graph, or DI container.

### How does Ekam compare to Orbit MVI, Mavericks, MVIKotlin, Mobius, and FlowMVI?
Ekam combines a **pure synchronous reducer** (like Mobius/MVIKotlin) with **declarative per-key concurrency** (`Latest`/`Sequential`/`Drop`/`Concurrent`), **built-in `Loadable<T>` & `PagedState<T>`**, **R8-safe `StateSaver`**, **in-app Time-Travel + AI Trace JSON**, **15 pluggable platform ports**, and a **3-layer testing pyramid**.
- **When should you pick another framework?** If you need production **Kotlin Multiplatform iOS/Web/JS targets shipping today**, consider **Orbit MVI**, **FlowMVI**, or **MVIKotlin**. Ekam 1.0 keeps `:ekam-core` 100% pure Kotlin JVM (KMP-ready) while focusing deeply on production Android + Jetpack Compose ergonomics.

### Do I need Hilt, Koin, or a specific DI framework?
**No.** Ekam has zero dependency on Hilt or Koin. `EkamViewModel` and `EkamPlatform` work out of the box with **Hilt**, **Koin**, or **zero-framework Manual DI** (see **[Tutorial 7: Dependency Injection](tutorials/07-dependency-injection.md)**). An optional `:ekam-hilt` module with pre-wired `@Singleton` bindings for all 15 ports is on the roadmap.

### Do I need `google-services.json`, Firebase, or any API keys to start using Ekam?
**No.** Calling `EkamPlatform.default(applicationContext)` works immediately with **zero `google-services.json`, zero API keys, and zero external accounts**. You only add `google-services.json` if you explicitly choose Firebase adapters (Analytics, Crashlytics, Remote Config, Auth), or vendor keys if you swap in Sentry, LaunchDarkly, Statsig, etc. See **[Built-In Defaults & Setup Requirements](tutorials/05-customizing-platform-ports.md#built-in-defaults--setup-requirements)**.

---

## 2. State, Effects & Jetpack Compose

### When should something be in `State` vs. a one-shot `Effect`?
Use this rule of thumb: **"If the user rotates the phone 2 seconds later, should it still be on screen?"**
- **Yes → Put it in `State` (`EkamState`):** Loading spinners, inline form errors, offline banners, confirmation alert dialogs, modal bottom sheets, selected filters, loaded lists.
- **No → Emit a one-shot `Effect` (`EkamEffect`):** Snackbars, toasts, navigation transitions, haptic feedback, opening a share sheet, triggering Play In-App Review.

### Can one-shot `Effect`s be lost on screen rotation or trigger twice?
**No.** `EkamStore` backs `effects` with a buffered `Channel(Channel.BUFFERED)` exposed via `receiveAsFlow()`, and `store.CollectEffects { ... }` collects inside `repeatOnLifecycle(Lifecycle.State.STARTED)` on `Dispatchers.Main.immediate`.
- While the Activity is briefly rotating (`STOPPED`), effects stay safely buffered in the Channel until the new Activity reaches `STARTED`.
- Each effect is delivered **at most once** (never replayed like `StateFlow`).
- `CollectEffects` wraps your callback in `rememberUpdatedState(onEffect)`, so recompositions always invoke the **latest lambda** without restarting collection.

### Why must `EkamState` be immutable? What happens if I mutate a list in state?
Jetpack Compose relies on structural equality (`equals`) to skip unnecessary recompositions, and `TimeTravelObserver` stores historical snapshots in memory. If you mutate a `MutableList` in place, Compose misses updates and Time-Travel history gets corrupted.
In debug builds, `StrictModeValidator` inspects state fields on every transition and emits an actionable `StrictModeWarning` (visible in the Inspector and AI Trace JSON) whenever a mutable collection or a slow reducer (`> 16ms`) is detected.

### Why use `Loadable<T>` and `PagedState<T>` instead of `isLoading: Boolean` + `error: String?`?
Separate boolean/nullable flags allow impossible states like `isLoading = true && error != null && items.isEmpty()`.
- **`Loadable<T>`** (`Idle`, `Loading(previous)`, `Success(data)`, `Failure(error, previous)`) makes impossible states unrepresentable at compile time and preserves `previous` data for smooth pull-to-refresh / stale-while-revalidate UX via `RenderLoadable`.
- **`PagedState<T>`** tracks `items`, `nextCursor`, `initialLoad`, `appendLoad`, and `endReached` cleanly and pairs with `ConcurrencyPolicy.Drop` to eliminate duplicate page loads.

---

## 3. Concurrency, Ordering & Error Handling

### How does Ekam guarantee intent ordering under rapid taps or high-frequency streams?
Every `dispatch(intent)` and `send(intent)` feeds into a **single serialized FIFO actor `Channel<QueuedIntent<I>>(Channel.UNLIMITED)`** inside `EkamStore`. Intents are reduced, persisted (`onStatePersisted`), observed (`StoreObserver`), emitted (`effects`), and scheduled (`commands`) in **strict arrival order** — eliminating mutex contention races and out-of-order `SavedStateHandle` overwrites.

### Which `ConcurrencyPolicy` should I choose for my `EkamCommand`?
| Real-World Use Case | Recommended Policy | Behavior |
| :--- | :--- | :--- |
| Type-ahead search, filter change, pull-to-refresh, AI streaming | `ConcurrencyPolicy.Latest` | Cancels the in-flight job on the same `concurrencyKey` and starts the newest one |
| Checkout submit, payment button, pagination "Load More" | `ConcurrencyPolicy.Drop` | Ignores duplicate triggers while a job with the same `concurrencyKey` is already running |
| Cart quantity +/-, bookmark toggle queue, ordered DB writes | `ConcurrencyPolicy.Sequential` | Executes commands sharing the same `concurrencyKey` strictly one-by-one in FIFO order |
| Independent analytics calls, parallel dashboard widgets | `ConcurrencyPolicy.Concurrent` | Runs immediately in parallel without cancelling or blocking peers |

### Can I use dynamic per-item `concurrencyKey`s (e.g., `"like_post_${post.id}"`) on an infinite feed?
**Yes — safely, with zero memory or coroutine leaks.** `EkamStore` automatically evicts completed keys from `Latest`, `Drop`, and `Sequential` tracking structures as soon as their work finishes (and idle `Sequential` workers exit cleanly when their queue drains).

### Why didn't `Command.retryPolicy` retry my `EkamHttpClient` error?
`EkamHttpClient.execute()` returns `EkamResult.Failure` instead of throwing, whereas `EkamStore`'s `RetryPolicy` activates when `EffectHandler.handle()` throws an exception.
To opt into automatic retries cleanly, call **`.throwIfRecoverable()`** (retries recoverable failures like `HTTP_500`, `HTTP_503`, `NETWORK_ERROR`, while passing non-recoverable `HTTP_400`/`HTTP_404` straight through) or **`.getOrThrow()`**:

```kotlin
override suspend fun handle(command: Command, emit: suspend (Intent) -> Unit) {
  when (command) {
    is Command.LoadProfile -> {
      val response = platform.httpClient.execute(EkamHttpRequest("https://api.example.com/me"))
        .throwIfRecoverable() // Automatically triggers Command.retryPolicy on 5xx/network errors!
      when (response) {
        is EkamResult.Success -> emit(Intent.Loaded(response.value.body))
        is EkamResult.Failure -> emit(Intent.Failed(response.error)) // Non-recoverable 4xx
      }
    }
  }
}
```

### How does `RetryPolicy` prevent thundering-herd retry storms after an outage?
`RetryPolicy` supports both **`maxDelayMs`** (default `30_000L`, capping exponential backoff) and **`jitterFactor`** (`0.0..1.0`, e.g., `0.2` for ±20% randomized jitter so thousands of devices don't hammer your backend at the exact same millisecond). `jitterFactor` defaults to `0.0` so virtual-time unit tests stay 100% deterministic.

### What happens if an `EventSource` Flow (WebSocket, Room, Firestore) throws an exception?
`EkamStore` wraps every `EventSource` collection in a crash-isolation guard:
1. It notifies all `StoreObserver`s via `onEventSourceError(storeName, sourceName, throwable)` (which `CrashBreadcrumbObserver` automatically forwards to `EkamCrashReporter`).
2. If you supplied `onError = { err -> MyIntent.StreamFailed(err) }` on the `eventSource(...)`, Ekam feeds that recovery intent straight into your `Reducer` so the UI never hangs silently, and the store remains healthy for future intents.

---

## 4. Process Death, Navigation & Multi-Screen Stacks

### Why does Ekam use `StateSaver` instead of `@Parcelize` on the whole `State` class?
Android's Binder transaction limit is **~1 MB across the entire Activity stack**. Serializing an entire `State` (including loaded catalog lists, images, or `PagedState` items) causes `TransactionTooLargeException` crashes and breaks under R8 obfuscation.
`StateSaver` persists **only compact user drafts** (search query, selected tab, form text, cursor) as primitive key-value pairs bridged onto `SavedStateHandle` with an `"ekam_"` prefix so it never collides with Jetpack Navigation arguments.

### How does `SavedStateHandleBridge` handle cleared fields and frequent state updates?
- `EkamStore` skips `onStatePersisted` whenever `nextState == previousState`.
- `SavedStateHandleBridge.save()` automatically **removes stale `"ekam_"`-prefixed keys** that are no longer emitted by `StateSaver.save(state)` (without touching Navigation arguments) and skips writing unchanged keys.

### How do I prevent a stuck `isLoading = true` spinner after process death?
Always reset transient flags (`isLoading = false`, `isSubmitting = false`, `Loadable.Idle`) inside `StateSaver.restore(saved, fallback)` — only restore durable user input/selection fields, and let `bootstrapCommands` re-fetch fresh data when the ViewModel recreates.

### What happens if the user pushes two instances of the same screen (`ProductDetail A → ProductDetail B`)?
Each screen gets its own `ViewModel` and `EkamStore` instance. `EkamInspectorRegistry` maintains an **instance-safe stack per store name**: when `ProductDetail B` is popped and `onCleared()` calls `store.close()`, `ProductDetail A` is automatically restored as the active handle in the Inspector instead of being wiped out.

---

## 5. Production Hardening, Performance & Platform Ports

### Does `TimeTravelObserver` or `StrictModeValidator` hurt performance in release builds?
By default, both are enabled for a great out-of-the-box developer experience. In production apps, call **one line** in `Application.onCreate()`:

```kotlin
EkamRuntimeConfig.configure(isDebug = BuildConfig.DEBUG)
```

When `isDebug = false`, every newly created `EkamStore`, `ekamStore { }`, and `EkamViewModel` skips `TimeTravelObserver` snapshot retention, skips `StateDiffCalculator` parsing, skips `StrictModeValidator` field inspection, and skips `EkamInspectorRegistry` registration — giving **zero debug overhead in release APKs**.

### How does Ekam handle OAuth2 `401 Unauthorized` token refresh across concurrent requests?
Override `refreshAccessToken(failedToken: String?)` on your `EkamSessionProvider`. `AuthHeaderNetworkInterceptor` wraps token refresh inside a **single-flight `Mutex`**: if 5 parallel API calls fail with `HTTP_401` simultaneously, only **one** refresh network call runs, the other 4 reuse the newly minted token, and each request replays once (and returns `HTTP_401` cleanly without looping if refresh fails).

### Does `WorkManagerEkamScheduler` handle offline constraints and real job status?
**Yes.** Pass `requiresNetwork = true` and `initialBackoffDelayMs` in `EkamWorkRequest`. `WorkManagerEkamScheduler` attaches `NetworkType.CONNECTED` constraints + `BackoffPolicy.EXPONENTIAL` and observes `WorkManager.getWorkInfosForUniqueWorkFlow(uniqueName)` to stream real `Enqueued → Running → Succeeded / Failed / Cancelled` states (while falling back cleanly in headless Robolectric tests where WorkManager isn't initialized).

### How does On-Device AI (`HybridOnDeviceAi`) behave on emulators or older Android phones?
`HybridOnDeviceAi` checks `MlKitGeminiNanoOnDeviceAi` (Android AICore, API 26+) first. On supported Pixel/AICore devices, inference runs on hardware Gemini Nano with zero network calls and zero API keys. On emulators, older Android versions (API 24–25), or devices without AICore, it falls back seamlessly to `LocalOnDeviceNlpAi` so features never crash.

---

## 6. Testing & Debugging

### Do I need an Android emulator to test Ekam features?
**No.** Ekam's **70 / 20 / 10 Testing Pyramid** runs 90% of tests on the local JVM in seconds:
- **Layer 1 (70% — Pure JVM, ~5ms):** `store.test(this) { send(...); advanceUntilIdle(); assertState { ... }; assertEffects(...) }` with `TestClock`, `TestEkamDispatchers`, and `FakeEkamPlatform`.
- **Layer 2 (20% — Robolectric, ~1–2s):** `EkamComposeRobot` (`given / whenUser / thenVerify`) rendering real Jetpack Compose UI without an emulator.
- **Layer 3 (10% — Device/CI):** Android Studio Journeys (`.journey.xml`) for release-gating end-to-end flows.

### How does Time-Travel Debugging avoid re-firing network calls or analytics?
`store.timeTravelTo(index)` swaps `_state.value` directly to the recorded immutable `stateSnapshot` **without** re-running `Reducer.reduce()`, `EffectHandler.handle()`, or emitting `EkamEffect`s. Dispatching any new live intent automatically calls `resumeLive()` so the user never gets stuck in historical state.

---

## 7. Building Apps with LLMs & AI Coding Assistants

### How can I feed Ekam MVI documentation into Claude, Cursor, Antigravity, OpenCode, Copilot, or ChatGPT?
Ekam publishes two **machine-optimized LLM context files** directly on GitHub Pages following the [`llms.txt`](https://llmstxt.org/) standard:

- **Compact Index (`llms.txt`):** `https://nagasubscribe-collab.github.io/Ekam/llms.txt` — Fast overview + links to every tutorial, ADR, and guide (~2K tokens).
- **Complete Self-Contained Context Pack (`llms-full.txt`):** `https://nagasubscribe-collab.github.io/Ekam/llms-full.txt` — **One single file** containing Ekam's full API surface, hardened concurrency/retry rules, 3-file feature template, Compose bindings, Hilt/Koin/Manual DI snippets, 15 Platform Ports reference, testing templates, and Top 10 Anti-Patterns.

**How to use it in your own Android project:**
- **Cursor / Windsurf / Cline:** Reference `@https://nagasubscribe-collab.github.io/Ekam/llms-full.txt` in chat, or add it as a custom Doc URL (`@Docs → Add new doc`).
- **Claude Code / OpenCode / Antigravity:** Download once into your repo (`curl -o docs/ekam-llms-full.txt https://nagasubscribe-collab.github.io/Ekam/llms-full.txt`) and reference it in your `CLAUDE.md` or `AGENTS.md`.
- **ChatGPT / Gemini Web / Android Studio Gemini:** Paste the URL or attach `llms-full.txt` before asking the model to scaffold a feature or write tests.

### What is the difference between `llms.txt`, `llms-full.txt`, and `AGENTS.md`?
- **`AGENTS.md` / `CLAUDE.md`:** Short project-level guardrails auto-loaded by agentic IDEs in every session (~600 tokens).
- **`llms.txt`:** Standardized lightweight sitemap for AI agents browsing docs by URL.
- **`llms-full.txt`:** Everything an LLM needs in **one single prompt/file** to write compile-accurate Ekam MVI 1.0 code in a brand-new Android repository without hallucinating APIs.

---

## 8. Licensing, Roadmap & Contributing

### What license does Ekam MVI use? Can I use it in commercial apps?
Ekam MVI is licensed under the **Apache License 1.0** — the same permissive license used by Jetpack Compose, Kotlin, Orbit MVI, Mavericks, MVIKotlin, Mobius, and FlowMVI. You can freely use, modify, and ship it in commercial and closed-source Android apps.

### How do I install Ekam MVI `1.0.0` in my Android project right now?
All 6 artifacts (`ekam-core`, `ekam-platform`, `ekam-android`, `ekam-testing`, `ekam-bom`, and `ekam-catalog`) are published at version **`1.0.0`** on **GitHub Packages** (`https://maven.pkg.github.com/nagasubscribe-collab/ekam`). Add the repository in `settings.gradle.kts` with a GitHub Personal Access Token (`read:packages` scope), then import `platform("com.ekam.mvi:ekam-bom:1.0.0")` (or `com.ekam.mvi:ekam-catalog:1.0.0`). See the copy-paste snippets in **[Getting Started](getting-started.md#step-1-add-ekam-100-to-your-gradle-project)** and **[Tutorial 6](tutorials/06-gradle-bom-and-publishing.md)**.

### What is on the roadmap?
1. Optional **`:ekam-hilt`** module (`@Singleton` bindings for all 15 `EkamPlatform` ports + `@IntoSet` multibindings for `StoreObserver` & `EkamNetworkInterceptor`)
2. **Kotlin Multiplatform (`iosMain` / `desktopMain`)** targets for `:ekam-core` and `:ekam-testing`
3. **Android Lint / Detekt Rule Pack** catching mutable state & direct vendor SDK imports at compile time
4. Ready-made **adapter artifacts** (`ekam-adapter-firebase`, `ekam-adapter-launchdarkly`, `ekam-adapter-sentry`)
5. **Maven Central** publishing for `com.ekam.mvi:ekam-*` *(GitHub Packages `1.0.0` is already live!)*

### Where do I report bugs or contribute?
Open a **GitHub Issue** or **Pull Request** at [github.com/nagasubscribe-collab/Ekam](https://github.com/nagasubscribe-collab/Ekam). For runtime bugs, tap the floating **TRACE** pill in the showcase app → **Copy AI Trace JSON** and paste it into your issue!
