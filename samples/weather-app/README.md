# Ekam Weather Sample

Standalone Android + Jetpack Compose sample demonstrating **Ekam MVI 1.0** against the free, no-API-key [Open-Meteo](https://open-meteo.com/) geocoding and forecast APIs.

## Package Structure

- `com.example.ekamweather.domain` — Pure Kotlin models (`WeatherModels.kt`) and the `WeatherRepository` interface (zero Android, Compose, or HTTP imports).
- `com.example.ekamweather.data` — `OpenMeteoWeatherRepository` (over `:ekam-platform`'s `EkamHttpClient` / `OkHttpEkamClient`) and zero-reflection `OpenMeteoParser`.
- `com.example.ekamweather.presentation` — Ekam MVI `WeatherContract` (`WeatherState`, `WeatherIntent`, `WeatherEffect`, `WeatherStateSaver`), `createWeatherStore` DSL, and `WeatherViewModel`.
- `com.example.ekamweather.ui` — Jetpack Compose `WeatherScreen` consuming `collectState()` and `CollectEffects`.
- `com.example.ekamweather` — App composition root (`WeatherApp`, `MainActivity`).

## Run tests and build

```bash
./gradlew -p samples/weather-app :app:testDebugUnitTest :app:assembleDebug
```
