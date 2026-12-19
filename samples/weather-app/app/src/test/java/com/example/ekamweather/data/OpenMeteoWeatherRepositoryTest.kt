package com.example.ekamweather.data

import com.ekam.mvi.core.EkamError
import com.ekam.mvi.core.EkamErrorException
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.platform.EkamHttpClient
import com.ekam.mvi.platform.EkamHttpRequest
import com.ekam.mvi.platform.EkamHttpResponse
import com.example.ekamweather.domain.WeatherCity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenMeteoWeatherRepositoryTest {

  private val newYork = WeatherCity("New York", "New York, United States", 40.7128, -74.0060)

  @Test
  fun `searchCities encodes query and parses Open-Meteo geocoding response`() = runTest {
    var capturedRequest: EkamHttpRequest? = null
    val client = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
        capturedRequest = request
        return EkamResult.Success(
          EkamHttpResponse(
            statusCode = 200,
            body = """
              {
                "results": [
                  {
                    "name": "New York",
                    "country": "United States",
                    "admin1": "New York",
                    "latitude": 40.7128,
                    "longitude": -74.006
                  }
                ]
              }
            """.trimIndent(),
          ),
        )
      }
    }

    val repository = OpenMeteoWeatherRepository(httpClient = client)
    val results = repository.searchCities("  New York  ")

    assertEquals(1, results.size)
    assertEquals("New York", results.single().name)
    assertTrue(
      capturedRequest?.url.orEmpty()
        .startsWith("https://geocoding-api.open-meteo.com/v1/search?name=New+York&count=5"),
    )
  }

  @Test
  fun `fetchWeather builds forecast URL and decodes current and daily weather`() = runTest {
    var capturedUrl = ""
    val client = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> {
        capturedUrl = request.url
        return EkamResult.Success(
          EkamHttpResponse(
            statusCode = 200,
            body = """
              {
                "current": {
                  "time": "2026-12-18T12:00",
                  "temperature_2m": 3.5,
                  "relative_humidity_2m": 60,
                  "apparent_temperature": 0.2,
                  "weather_code": 0,
                  "wind_speed_10m": 15.0
                },
                "daily": {
                  "time": ["2026-12-18"],
                  "weather_code": [0],
                  "temperature_2m_max": [6.0],
                  "temperature_2m_min": [-1.5]
                }
              }
            """.trimIndent(),
          ),
        )
      }
    }

    val repository = OpenMeteoWeatherRepository(httpClient = client)
    val report = repository.fetchWeather(newYork)

    assertTrue(capturedUrl.contains("latitude=40.7128"))
    assertTrue(capturedUrl.contains("longitude=-74.006"))
    assertTrue(capturedUrl.contains("forecast_days=5"))
    assertEquals(3.5, report.temperatureC, 0.001)
    assertEquals(1, report.dailyForecast.size)
  }

  @Test
  fun `http client failures throw EkamErrorException preserving recoverability`() = runTest {
    val client = object : EkamHttpClient {
      override suspend fun execute(request: EkamHttpRequest): EkamResult<EkamHttpResponse> =
        EkamResult.Failure(
          EkamError(code = "HTTP_503", message = "Service unavailable", recoverable = true),
        )
    }

    val repository = OpenMeteoWeatherRepository(httpClient = client)
    val failure = runCatching { repository.fetchWeather(newYork) }.exceptionOrNull()

    assertTrue(failure is EkamErrorException)
    val ekamFailure = failure as EkamErrorException
    assertEquals("HTTP_503", ekamFailure.error.code)
    assertTrue(ekamFailure.error.recoverable)
  }
}
