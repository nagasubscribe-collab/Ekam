# Ekam Weather Sample (15-Port Reference)

Standalone Android + Jetpack Compose sample demonstrating **Ekam MVI 1.0 (Unified 6-Verb MVI DSL)** and all **15 Ekam Platform Ports** against the free, no-API-key [Open-Meteo](https://open-meteo.com/) geocoding and forecast APIs.

## Package Structure

- `com.example.ekamweather.domain` — Pure Kotlin models (`WeatherModels.kt`), pure domain policies (`WeatherBriefingPolicy.kt` for AI outfit-tip prompt construction and temperature unit conversion/parsing), and the `WeatherRepository` interface (zero Android, Compose, or HTTP imports).
- `com.example.ekamweather.data` — `OpenMeteoWeatherRepository` (over `:ekam-platform`'s `EkamHttpClient`) and zero-reflection `OpenMeteoParser`.
- `com.example.ekamweather.presentation` — Plain-Kotlin `WeatherContract` (`WeatherState`, `WeatherAction`, `WeatherEvent`, `WeatherStateSaver`), `WeatherPlatformPorts`, standalone `WeatherStore` (built with `createStore`, `persistence`, and `onClose = { updateChild.close() }`), thin `WeatherViewModel` (`savedStateHandle.persist(...)` + `viewModelScope` + `store.close()` in `onCleared()`), and focused `StoreBuilder` decomposition files:
  - `WeatherEventSources.kt` (`registerWeatherStreams`) — declarative `observe(..., ObserveMode.WhileSubscribed)` streams for connectivity, feature flags, experiments, and session state.
  - `WeatherForecastHandlers.kt` (`registerForecastHandlers`) — `on<WeatherAction>` handlers for forecast loading, debounced city search (`task(..., mode = TaskMode.Latest, debounce = ...)`), and day-detail navigation (`emitEvent`).
  - `WeatherPlatformHandlers.kt` (`registerPreferencesAndAiHandlers`, `registerPlatformControlHandlers`) — durable preferences, background sync, on-device AI briefings, QA/session controls, and native child-store composition (`observe(updateChild.state)` / `observe(updateChild.events)`).
- `com.example.ekamweather.ui` — Jetpack Compose `WeatherScreen` (using `CollectEvents`), `DayDetailScreen`, and interactive `PlatformPortsDialog`.
- `com.example.ekamweather` — App composition root (`WeatherApp` wiring `EkamPlatform.build(this)` and `MainActivity` wiring `ComposeEkamNavigator`).

## How this sample relates to the production architecture guide

This sample follows the boundaries described in the [Production Android Structure guide](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure), keeping them as packages inside one Gradle `:app` module so the sample stays self-contained while demonstrating all three store-decomposition tools (pure domain policies, focused `StoreBuilder` handler files, and native child-store composition):

| Guide responsibility | Weather sample location |
|---|---|
| App composition root, navigation, platform setup | `com.example.ekamweather` — `WeatherApp`, `MainActivity` |
| Domain models, pure policies, and repository contract | `domain/` — `WeatherModels.kt`, `WeatherBriefingPolicy.kt`, `WeatherRepository.kt` |
| Repository implementation and API parsing | `data/` — `OpenMeteoWeatherRepository.kt`, `OpenMeteoParser.kt` |
| Feature contract, standalone store, decomposed handlers, thin ViewModel, platform ports | `presentation/` — `WeatherContract.kt`, `WeatherStore.kt`, `WeatherEventSources.kt`, `WeatherForecastHandlers.kt`, `WeatherPlatformHandlers.kt`, `WeatherPlatformPorts.kt` |
| Compose screens and feature UI | `ui/` — `WeatherScreen.kt`, `DayDetailScreen.kt`, `PlatformPortsDialog.kt` |

For a larger product, promote these package boundaries into Gradle modules only when independent reuse, build isolation, ownership, or team boundaries make that worthwhile. The architectural separation is already present; the Gradle-module split is an optional scaling decision. See the guide's [suggested source layout](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure?id=suggested-source-layout) for the larger-app example.

## All 15 Platform Ports Showcased

| Port | Usage in `samples/weather-app` |
|---|---|
| `analytics` | Automatic `TrackableIntent` tracking on `WeatherAction` via `AnalyticsStoreObserver` + `trackScreen("WeatherHome")` |
| `crashReporter` | Automatic breadcrumbs via `CrashBreadcrumbObserver` + `recordException` on forecast failures |
| `logger` | Structured `d`/`i`/`w` logs on fetches, city search errors, and background sync |
| `performanceTracer` | Automatic `http:GET` spans + `PerformanceStoreObserver` transition spans |
| `sessionProvider` | Guest ↔ Signed-In toggle via `observe(..., ObserveMode.WhileSubscribed)` (updates greeting & experiment bucketing) |
| `httpClient` | Open-Meteo geocoding + 5-day forecast + custom `User-Agent` `EkamNetworkInterceptor` |
| `keyValueStore` | Persists durable temperature unit and background-sync preference across cold restarts |
| `featureFlags` | Live `observe(..., ObserveMode.WhileSubscribed)` toggles for `weather_ai_briefing` and `weather_5day_forecast` |
| `experiments` | Typed A/B test (`weather_hero_layout`: `Detailed` vs `Compact`) observed via `observe(...)` with deduplicated exposure |
| `connectivity` | `observe(..., ObserveMode.WhileSubscribed)` driving the Offline banner + auto-refresh on reconnect |
| `navigator` | `WeatherEvent.NavigateToDay` → `CollectEvents` → `ComposeEkamNavigator` → `DayDetailScreen` |
| `appUpdater` | `createAppUpdateChildStore` composed natively via `observe(updateChild.state)` / `observe(updateChild.events)` and owned via `onClose = { updateChild.close() }` |
| `appReviewer` | Throttled `recordQualifyingAction` after exploring cities |
| `workScheduler` | Background forecast sync toggle (`enqueueUnique` / `cancel`) |
| `onDeviceAi` | Private on-device "AI Outfit Tip" via `buildWeatherBriefingPrompt` + `HybridOnDeviceAi.generateText` |

## Run tests and build

```bash
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```
