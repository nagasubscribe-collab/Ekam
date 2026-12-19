package com.example.ekamweather.domain

interface WeatherRepository {
  suspend fun searchCities(query: String): List<WeatherCity>
  suspend fun fetchWeather(city: WeatherCity): WeatherReport
}
