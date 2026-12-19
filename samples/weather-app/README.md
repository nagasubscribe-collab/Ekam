# Ekam Weather Sample (15-Port Reference)

Standalone Android + Jetpack Compose sample demonstrating **Ekam MVI 1.0** and all **15 Ekam Platform Ports** against the free, no-API-key [Open-Meteo](https://open-meteo.com/) geocoding and forecast APIs.

## Package Structure

- `com.example.ekamweather.domain` — Pure Kotlin models (`WeatherModels.kt`) and `WeatherRepository` interface (zero Android, Compose, or HTTP imports).
- `com.example.ekamweather.data` — `OpenMeteoWeatherRepository` (over `:ekam-platform`'s `EkamHttpClient`) and zero-reflection `OpenMeteoParser`.
- `com.example.ekamweather.presentation` — Ekam MVI `WeatherContract`, `WeatherPlatformPorts`, `WeatherStore` (using `on<Intent>`, `source`, `child`, `persist`), and `WeatherViewModel`.
- `com.example.ekamweather.ui` — Jetpack Compose `WeatherScreen`, `DayDetailScreen`, and interactive `PlatformPortsDialog`.
- `com.example.ekamweather` — App composition root (`WeatherApp` wiring `EkamPlatform.build(this)` and `MainActivity` wiring `ComposeEkamNavigator`).

## How this sample relates to the production architecture guide

This sample follows the boundaries described in the [Production Android Structure guide](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure), but keeps them as packages inside one Gradle `:app` module. That is intentional: the sample is a self-contained reference app, not a template that requires a multi-module build.

| Guide responsibility | Weather sample location |
|---|---|
| App composition root, navigation, platform setup | `com.example.ekamweather` — `WeatherApp`, `MainActivity` |
| Domain models and repository contract | `domain/` |
| Repository implementation and API parsing | `data/` |
| Feature contract, store, ViewModel, platform ports | `presentation/` |
| Compose screens and feature UI | `ui/` |

For a larger product, promote these package boundaries into Gradle modules only when independent reuse, build isolation, ownership, or team boundaries make that worthwhile. The architectural separation is already present; the Gradle-module split is an optional scaling decision. See the guide's [suggested source layout](https://nagasubscribe-collab.github.io/Ekam/#/guides/production-android-structure?id=suggested-source-layout) for the larger-app example.

## All 15 Platform Ports Showcased

| Port | Usage in `samples/weather-app` |
|---|---|
| `analytics` | Automatic `TrackableIntent` tracking via `AnalyticsStoreObserver` + `trackScreen("WeatherHome")` |
| `crashReporter` | Automatic breadcrumbs via `CrashBreadcrumbObserver` + `recordException` on forecast failures |
| `logger` | Structured `d`/`i`/`w` logs on fetches, city search errors, and background sync |
| `performanceTracer` | Automatic `http:GET` spans + `PerformanceStoreObserver` transition spans |
| `sessionProvider` | Guest ↔ Signed-In toggle via `EventSource` (updates greeting & experiment bucketing) |
| `httpClient` | Open-Meteo geocoding + 5-day forecast + custom `User-Agent` `EkamNetworkInterceptor` |
| `keyValueStore` | Persists durable temperature unit and background-sync preference across cold restarts |
| `featureFlags` | Live `EventSource` toggles for `weather_ai_briefing` and `weather_5day_forecast` |
| `experiments` | Typed A/B test (`weather_hero_layout`: `Detailed` vs `Compact`) with deduplicated exposure |
| `connectivity` | `EventSource` (`WhileSubscribed`) driving the Offline banner + auto-refresh on reconnect |
| `navigator` | `WeatherEffect.NavigateToDay` → `ComposeEkamNavigator` → `DayDetailScreen` |
| `appUpdater` | `createAppUpdateChildStore` composed via `child(..., ChildStoreOwnership.OWNED)` |
| `appReviewer` | Throttled `recordQualifyingAction` after exploring cities |
| `workScheduler` | Background forecast sync toggle (`enqueueUnique` / `cancel`) |
| `onDeviceAi` | Private on-device "AI Outfit Tip" via `HybridOnDeviceAi.generateText` |

## Run tests and build

```bash
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```
