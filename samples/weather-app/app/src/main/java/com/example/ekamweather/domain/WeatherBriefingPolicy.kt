package com.example.ekamweather.domain

/**
 * Pure domain policies for weather briefing prompts and user unit preferences.
 * Kept outside the Ekam store so business rules remain independently testable without
 * coroutines, Android, or store runtime dependencies.
 */
fun buildWeatherBriefingPrompt(
  report: WeatherReport,
  unit: TemperatureUnit,
): String {
  val tempLabel = formatTemperature(report.temperatureC, unit)
  val condition = describeWmoWeatherCode(report.weatherCode)
  return "Give a concise 1-sentence outfit and commute tip for ${report.city.name}: " +
    "$tempLabel, $condition, wind ${report.windSpeedKmh} km/h, humidity ${report.humidityPercent}%."
}

fun nextTemperatureUnit(current: TemperatureUnit): TemperatureUnit =
  when (current) {
    TemperatureUnit.Celsius -> TemperatureUnit.Fahrenheit
    TemperatureUnit.Fahrenheit -> TemperatureUnit.Celsius
  }

fun parseTemperatureUnit(raw: String): TemperatureUnit? =
  raw.takeIf { it.isNotBlank() }?.let { name ->
    runCatching { TemperatureUnit.valueOf(name) }.getOrNull()
  }
