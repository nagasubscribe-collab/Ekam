package com.example.ekamweather.domain

import kotlin.math.round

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
  return "${round(value).toInt()}${unit.symbol}"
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
