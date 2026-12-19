package com.example.ekamweather

import android.app.Application
import com.ekam.mvi.platform.OkHttpEkamClient
import com.example.ekamweather.weather.OpenMeteoWeatherRepository
import com.example.ekamweather.weather.WeatherRepository

/** Application composition root wiring Open-Meteo over Ekam's OkHttpEkamClient. */
class WeatherApp : Application() {
  val weatherRepository: WeatherRepository by lazy {
    OpenMeteoWeatherRepository(httpClient = OkHttpEkamClient())
  }
}
