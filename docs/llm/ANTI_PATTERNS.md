# Top 10 Ekam MVI Anti-Patterns (And How to Fix Them)

| # | Anti-Pattern | Why It Breaks MVI | Ekam 1.0 Fix |
| :-: | :--- | :--- | :--- |
| 1 | **Calling suspend functions inside `Reducer.reduce()`** | Breaks determinism, time-travel replay, and instant JVM tests. | Emit an `EkamCommand` in `Transition` and execute async work in `EffectHandler`. |
| 2 | **Modeling snackbars or navigation as `Boolean` flags in `State`** | Causes sticky toasts or double navigation on rotation/recomposition. | Emit a one-shot `EkamEffect` collected once via `store.CollectEffects { }`. |
| 3 | **Using `MutableList` / `var` fields inside `EkamState`** | `StateFlow` equality checks miss in-place mutations; breaks Compose stability. | Use immutable `data class` properties with read-only `List`/`Map`/`Set`. |
| 4 | **Skipping `ConcurrencyPolicy` on search or checkout** | Stale search responses overwrite newer typing; double-taps trigger duplicate orders. | Set `ConcurrencyPolicy.Latest` on search and `ConcurrencyPolicy.Drop` on submit/checkout. |
| 5 | **Calling `System.currentTimeMillis()` directly in reducers/handlers** | Makes time-dependent cooldowns and tests flaky. | Inject `EkamClock` (`platform.clock`) and use `TestClock` in tests. |
| 6 | **Hardcoding vendor SDKs (Firebase, LaunchDarkly, Retrofit) in features** | Locks every feature module to third-party APIs and slows builds. | Call `EkamPlatform` ports (`platform.analytics`, `platform.featureFlags`, `platform.experiments`, `platform.httpClient`). |
| 7 | **Launching untracked `viewModelScope.launch` inside Compose screens** | Bypasses `TimeTravelObserver`, `StrictModeValidator`, and `onError` crash shields. | Always dispatch an `EkamIntent` into `EkamStore`. |
| 8 | **Subscribing to infinite hot streams eagerly forever** | Wastes battery/network when the UI is backgrounded. | Wrap streams in `eventSource("id", SubscriptionMode.WhileSubscribed(2_000L)) { ... }`. |
| 9 | **Throwing uncaught exceptions from `EffectHandler`** | Crashes the coroutine scope and freezes the store. | Return `EkamResult` or implement `EffectHandler.onError(command, throwable)`. |
| 10 | **Using `Thread.sleep()` or raw Compose selectors directly in UI tests** | Creates brittle, unreadable test suites that break on copy changes. | Use `StoreTestHarness` for logic and `EkamComposeRobot` with `testTag`s for BDD UI specs. |
