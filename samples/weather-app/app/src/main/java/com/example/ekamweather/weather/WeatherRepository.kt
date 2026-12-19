package com.example.ekamweather.weather

import com.ekam.mvi.core.EkamErrorException
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.platform.EkamHttpClient
import com.ekam.mvi.platform.EkamHttpRequest
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

interface WeatherRepository {
  suspend fun searchCities(query: String): List<WeatherCity>
  suspend fun fetchWeather(city: WeatherCity): WeatherReport
}

/**
 * Production repository backed by the free, no-API-key Open-Meteo APIs:
 * - Geocoding: https://geocoding-api.open-meteo.com/v1/search
 * - Forecast:  https://api.open-meteo.com/v1/forecast
 */
class OpenMeteoWeatherRepository(
  private val httpClient: EkamHttpClient,
) : WeatherRepository {

  override suspend fun searchCities(query: String): List<WeatherCity> {
    val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
    val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
    return when (val result = httpClient.execute(EkamHttpRequest(url = url))) {
      is EkamResult.Success -> OpenMeteoParser.parseGeocodingResults(result.value.body)
      is EkamResult.Failure -> throw EkamErrorException(result.error)
    }
  }

  override suspend fun fetchWeather(city: WeatherCity): WeatherReport {
    val url = buildString {
      append("https://api.open-meteo.com/v1/forecast")
      append("?latitude=").append(city.latitude)
      append("&longitude=").append(city.longitude)
      append("&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m")
      append("&daily=weather_code,temperature_2m_max,temperature_2m_min")
      append("&forecast_days=5")
      append("&timezone=auto")
    }
    return when (val result = httpClient.execute(EkamHttpRequest(url = url))) {
      is EkamResult.Success -> OpenMeteoParser.parseForecast(city, result.value.body)
      is EkamResult.Failure -> throw EkamErrorException(result.error)
    }
  }
}
