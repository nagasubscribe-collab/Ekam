# Ekam MVI 1.0 — Architecture & Framework Specification

## 1. Philosophy
**Ekam** (*Sanskrit: "The One"*) enforces **Unidirectional Data Flow (UDF)** with a single immutable source of truth per screen (`EkamState`), pure synchronous transitions (`Reducer`), isolated asynchronous execution (`EffectHandler`), and pluggable platform ports (`EkamPlatform`).

## 2. Core Data Flow

```text
UI Event ──► EkamIntent ──► Pure Reducer(State, Intent)
                                  │
                     ┌────────────┼────────────┐
                     ▼            ▼            ▼
                 New State    EkamEffect   EkamCommand(key, ConcurrencyPolicy, RetryPolicy)
                     │            │            │
                     ▼            ▼            ▼
               StateFlow<S>   Channel<E>   EffectHandler.handle(Command) ──► Internal EkamIntent
                     │            │
                     └─────► Compose UI (collectState / CollectEffects)
```

## 3. Core Primitives (`:ekam-core`)
- **`EkamStore<S, I, C, E>`**: Thread-safe, coroutine-backed MVI runtime with bounded intent processing, per-key concurrency coordinator (`Latest`, `Sequential`, `Drop`, `Concurrent`), exponential retry wrapper (`RetryPolicy`), `onError` recovery hook, `EventSource` (`Eager` / `WhileSubscribed`), `StrictModeValidator`, `connectChild(...)` composition, and `TimeTravelObserver` + JSON trace export.
- **`SimpleEkamStore` (`ekamStore { }`)**: Tier-1 DSL wrapping `EkamStore` for zero-boilerplate local UI stores.
- **`Loadable<T>` & `PagedState<T>`**: First-class async resource and cursor pagination state containers.
- **`StateSaver<S>`**: Pure Kotlin serialization contract bridged onto Android `SavedStateHandle` in `:ekam-android`.

## 4. Platform Layer (`:ekam-platform`)
Provides 15 vendor-neutral ports unified in `EkamPlatform`:
1. `EkamAnalytics` (+ `AnalyticsStoreObserver`)
2. `EkamHttpClient` (`OkHttpEkamClient` + `LocalDemoEkamHttpClient`)
3. `EkamCrashReporter` (+ `CrashBreadcrumbObserver`)
4. `EkamPerformanceTracer` (`AndroidPerfettoTracer` + `PerformanceStoreObserver`)
5. `EkamLogger` (`DefaultEkamLogger`)
6. `EkamAppUpdater` (+ `AppUpdateChildStore`)
7. `EkamAppReviewer` (`DefaultThrottledAppReviewer`)
8. `EkamOnDeviceAi` (`MlKitGeminiNanoOnDeviceAi` + `LocalOnDeviceNlpAi` + `HybridOnDeviceAi` + `OnDeviceAiChildStore`)
9. `EkamFeatureFlags` (`DefaultFeatureFlags`)
10. `EkamExperiments` (`DefaultEkamExperiments` with FNV-1a sticky bucketing + exposure deduplication)
11. `EkamConnectivity` (`AndroidConnectivityMonitor`)
12. `EkamKeyValueStore` (`DataStoreKeyValueStore`)
13. `EkamNavigator` (`ComposeEkamNavigator`)
14. `EkamSessionProvider` (`DefaultSessionProvider` + `AuthHeaderNetworkInterceptor`)
15. `EkamWorkScheduler` (`WorkManagerEkamScheduler`)

## 5. Modular Distribution (`build-logic`, `:ekam-bom`, `:ekam-catalog`)
All framework artifacts publish under `com.ekam.mvi:*:1.0.0`, aligned by `:ekam-bom` and consumable through `:ekam-catalog` and 6 convention plugins (`ekam.kotlin.library`, `ekam.android.library`, `ekam.android.compose`, `ekam.android.feature`, `ekam.android.application`, `ekam.maven.publish`).

## 6. Architecture Decision Records
All 11 architectural trade-offs (with alternatives and pros/cons) are documented in `docs/adr/ADR-001.md` through `docs/adr/ADR-011.md` and browsable inside the **ADRs** tab of the showcase app.
