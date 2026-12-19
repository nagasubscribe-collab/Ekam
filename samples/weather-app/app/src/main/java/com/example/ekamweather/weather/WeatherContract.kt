package com.example.ekamweather.weather

import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver

data class WeatherCity(
  val name: String,
  val region: String,
  val latitude: Double,
  val longitude: Double,
) {
  val displayName: String
    get() = if (region.isBlank()) name else "$name, $region"
}

enum class TemperatureUnit(val symbol: String) {
  Celsius("°C"),
  Fahrenheit("°F"),
}

data class DailyForecast(
  val dateIso: String,
  val weatherCode: Int,
  val maxTempC: Double,
  val minTempC: Double,
)

data class WeatherReport(
  val city: WeatherCity,
  val observedAtIso: String,
  val temperatureC: Double,
  val feelsLikeC: Double,
  val humidityPercent: Int,
  val windSpeedKmh: Double,
  val weatherCode: Int,
  val dailyForecast: List<DailyForecast>,
)

data class WeatherState(
  val selectedCity: WeatherCity = PresetCities.first(),
  val unit: TemperatureUnit = TemperatureUnit.Celsius,
  val searchQuery: String = "",
  val searchResults: List<WeatherCity> = emptyList(),
  val isSearching: Boolean = false,
  val isLoading: Boolean = false,
  val report: WeatherReport? = null,
  val errorMessage: String? = null,
) : EkamState

sealed interface WeatherIntent : EkamIntent {
  data object LoadCurrent : WeatherIntent
  data object Refresh : WeatherIntent
  data class SearchQueryChanged(val query: String) : WeatherIntent
  data object ClearSearch : WeatherIntent
  data class SelectCity(val city: WeatherCity) : WeatherIntent
  data object ToggleUnit : WeatherIntent

  // Internal async task result intents
  data class SearchResultsLoaded(val query: String, val results: List<WeatherCity>) : WeatherIntent
  data class SearchFailed(val message: String) : WeatherIntent
  data class WeatherLoaded(val report: WeatherReport) : WeatherIntent
  data class WeatherLoadFailed(val message: String) : WeatherIntent
}

sealed interface WeatherEffect : EkamEffect {
  data class ShowMessage(val message: String) : WeatherEffect
}

val PresetCities: List<WeatherCity> = listOf(
  WeatherCity("San Francisco", "California, US", 37.7749, -122.4194),
  WeatherCity("New York", "New York, US", 40.7128, -74.0060),
  WeatherCity("London", "United Kingdom", 51.5072, -0.1276),
  WeatherCity("Tokyo", "Japan", 35.6762, 139.6503),
  WeatherCity("Bengaluru", "Karnataka, India", 12.9716, 77.5946),
)

fun formatTemperature(tempC: Double, unit: TemperatureUnit): String {
  val value = when (unit) {
    TemperatureUnit.Celsius -> tempC
    TemperatureUnit.Fahrenheit -> tempC * 9.0 / 5.0 + 32.0
  }
  return "${kotlin.math.round(value).toInt()}${unit.symbol}"
}

fun describeWmoWeatherCode(code: Int): String = when (code) {
  0 -> "Clear sky"
  1 -> "Mainly clear"
  2 -> "Partly cloudy"
  3 -> "Overcast"
  45, 48 -> "Foggy"
  51, 53, 55 -> "Drizzle"
  56, 57 -> "Freezing drizzle"
  61, 63, 65 -> "Rain"
  66, 67 -> "Freezing rain"
  71, 73, 75 -> "Snowfall"
  77 -> "Snow grains"
  80, 81, 82 -> "Rain showers"
  85, 86 -> "Snow showers"
  95 -> "Thunderstorm"
  96, 99 -> "Thunderstorm with hail"
  else -> "Conditions ($code)"
}

object WeatherStateSaver : StateSaver<WeatherState> {
  override val schemaVersion: Int = 1

  override fun save(state: WeatherState): Map<String, Any?> = mapOf(
    "city_name" to state.selectedCity.name,
    "city_region" to state.selectedCity.region,
    "city_lat" to state.selectedCity.latitude,
    "city_lon" to state.selectedCity.longitude,
    "unit" to state.unit.name,
  )

  override fun restore(saved: Map<String, Any?>, fallback: WeatherState): WeatherState {
    val name = saved["city_name"] as? String
    val region = saved["city_region"] as? String ?: ""
    val lat = (saved["city_lat"] as? Number)?.toDouble()
    val lon = (saved["city_lon"] as? Number)?.toDouble()
    val restoredCity = if (!name.isNullOrBlank() && lat != null && lon != null) {
      WeatherCity(name = name, region = region, latitude = lat, longitude = lon)
    } else {
      fallback.selectedCity
    }
    val restoredUnit = (saved["unit"] as? String)
      ?.let { runCatching { TemperatureUnit.valueOf(it) }.getOrNull() }
      ?: fallback.unit
    return fallback.copy(
      selectedCity = restoredCity,
      unit = restoredUnit,
    )
  }
}
