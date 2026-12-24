package com.example.ekamweather.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherBriefingPolicyTest {
  @Test
  fun `buildWeatherBriefingPrompt formats city, unit, condition, wind, and humidity`() {
    val report = WeatherReport(
      city = PresetCities.first(),
      observedAtIso = "2026-12-24T12:00",
      temperatureC = 20.0,
      feelsLikeC = 19.0,
      humidityPercent = 65,
      windSpeedKmh = 14.5,
      weatherCode = 0,
      dailyForecast = emptyList(),
    )

    val celsiusPrompt = buildWeatherBriefingPrompt(report, TemperatureUnit.Celsius)
    assertTrue(celsiusPrompt.contains(report.city.name))
    assertTrue(celsiusPrompt.contains(formatTemperature(20.0, TemperatureUnit.Celsius)))
    assertTrue(celsiusPrompt.contains(describeWmoWeatherCode(0)))
    assertTrue(celsiusPrompt.contains("wind 14.5 km/h"))
    assertTrue(celsiusPrompt.contains("humidity 65%"))

    val fahrenheitPrompt = buildWeatherBriefingPrompt(report, TemperatureUnit.Fahrenheit)
    assertTrue(fahrenheitPrompt.contains(formatTemperature(20.0, TemperatureUnit.Fahrenheit)))
  }

  @Test
  fun `nextTemperatureUnit toggles between Celsius and Fahrenheit`() {
    assertEquals(TemperatureUnit.Fahrenheit, nextTemperatureUnit(TemperatureUnit.Celsius))
    assertEquals(TemperatureUnit.Celsius, nextTemperatureUnit(TemperatureUnit.Fahrenheit))
  }

  @Test
  fun `parseTemperatureUnit parses valid names and returns null for blank or unknown values`() {
    assertEquals(TemperatureUnit.Celsius, parseTemperatureUnit("Celsius"))
    assertEquals(TemperatureUnit.Fahrenheit, parseTemperatureUnit("Fahrenheit"))
    assertNull(parseTemperatureUnit(""))
    assertNull(parseTemperatureUnit("   "))
    assertNull(parseTemperatureUnit("Kelvin"))
  }
}
