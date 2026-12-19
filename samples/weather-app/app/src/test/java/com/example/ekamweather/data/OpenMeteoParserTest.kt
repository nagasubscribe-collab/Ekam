package com.example.ekamweather.data

import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.describeWmoWeatherCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class OpenMeteoParserTest {

  private val seattle = WeatherCity("Seattle", "Washington, United States", 47.6062, -122.3321)

  @Test
  fun `open meteo parser decodes geocoding and forecast payloads`() {
    val geoJson = """
      {
        "results": [
          {
            "name": "Seattle",
            "country": "United States",
            "admin1": "Washington",
            "latitude": 47.60621,
            "longitude": -122.33207
          }
        ]
      }
    """.trimIndent()
    val cities = OpenMeteoParser.parseGeocodingResults(geoJson)
    assertEquals(1, cities.size)
    assertEquals("Seattle", cities.single().name)
    assertEquals("Washington, United States", cities.single().region)

    val forecastJson = """
      {
        "current": {
          "time": "2026-12-18T18:00",
          "temperature_2m": 8.4,
          "relative_humidity_2m": 81,
          "apparent_temperature": 6.1,
          "weather_code": 61,
          "wind_speed_10m": 12.6
        },
        "daily": {
          "time": ["2026-12-18", "2026-12-19"],
          "weather_code": [61, 3],
          "temperature_2m_max": [10.2, 9.5],
          "temperature_2m_min": [4.1, 3.2]
        }
      }
    """.trimIndent()
    val report = OpenMeteoParser.parseForecast(seattle, forecastJson)
    assertNotNull(report)
    assertEquals(8.4, report.temperatureC, 0.001)
    assertEquals(6.1, report.feelsLikeC, 0.001)
    assertEquals(81, report.humidityPercent)
    assertEquals(12.6, report.windSpeedKmh, 0.001)
    assertEquals("Rain", describeWmoWeatherCode(report.weatherCode))
    assertEquals(2, report.dailyForecast.size)
    assertEquals("2026-12-19", report.dailyForecast[1].dateIso)
  }
}
