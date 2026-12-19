# Ekam Weather Sample

Standalone Android + Jetpack Compose sample demonstrating **Ekam MVI 1.0** against the free, no-API-key [Open-Meteo](https://open-meteo.com/) geocoding and forecast APIs.

## What it demonstrates

- Canonical progressive `ekamStore<WeatherState, WeatherIntent, WeatherEffect>` DSL (`WeatherStore.kt`).
- Real network I/O over `:ekam-platform`'s `EkamHttpClient` / `OkHttpEkamClient` (`OpenMeteoWeatherRepository`).
- `ConcurrencyPolicy.Latest` for debounced city search and city-switching forecast cancellation.
- `RetryPolicy` automatic retry for recoverable network failures (`EkamErrorException`).
- Process-death persistence of the selected city and °C/°F unit via `EkamViewModel` + `WeatherStateSaver`.
- Deterministic Layer 1 JVM tests (`WeatherStoreTest.kt`) using `:ekam-testing` and a zero-reflection `OpenMeteoParser`.

## Run tests and build

```bash
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```
