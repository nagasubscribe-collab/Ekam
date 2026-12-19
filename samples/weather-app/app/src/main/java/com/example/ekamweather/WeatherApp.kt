package com.example.ekamweather

import android.app.Application
import com.ekam.mvi.platform.DefaultFeatureFlags
import com.ekam.mvi.platform.EkamNetworkInterceptor
import com.ekam.mvi.platform.EkamPlatform
import com.example.ekamweather.data.OpenMeteoWeatherRepository
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.presentation.WeatherFlags

/**
 * Application composition root wiring all 15 Ekam Platform ports (ADR-007) in a single
 * [EkamPlatform.build] block. Swap any port here without touching feature stores or UI.
 */
class WeatherApp : Application() {
  val platform: EkamPlatform by lazy {
    EkamPlatform.build(this) {
      featureFlags = DefaultFeatureFlags(
        initialValues = mapOf(
          WeatherFlags.AiBriefing.key to true,
          WeatherFlags.FiveDayForecast.key to true,
        ),
      )
      networkInterceptors = listOf(
        EkamNetworkInterceptor { request, proceed ->
          proceed(
            request.copy(
              headers = request.headers + ("User-Agent" to "EkamWeatherSample/1.0"),
            ),
          )
        },
      )
    }
  }

  val weatherRepository: WeatherRepository by lazy {
    OpenMeteoWeatherRepository(httpClient = platform.httpClient)
  }
}
