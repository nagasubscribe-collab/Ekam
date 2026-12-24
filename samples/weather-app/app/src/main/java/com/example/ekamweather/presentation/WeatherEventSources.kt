package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.EventSource
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Wires declarative Ekam 1.0 [EventSource] streams (Connectivity, Feature Flags, Experiments,
 * Session) and their corresponding state-projection handlers.
 */
internal fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.registerWeatherEventSources(
  ports: WeatherPlatformPorts,
) {
  source(
    object : EventSource<WeatherIntent> {
      override val name: String = "connectivity"
      override val mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(5_000L)
      override fun observe(): Flow<WeatherIntent> =
        ports.connectivity.status
          .map { it is ConnectivityStatus.Offline }
          .distinctUntilChanged()
          .map { WeatherIntent.ConnectivityChanged(it) }
    },
  )

  source(
    object : EventSource<WeatherIntent> {
      override val name: String = "flag_ai_briefing"
      override val mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(5_000L)
      override fun observe(): Flow<WeatherIntent> =
        ports.featureFlags.observeFlag(WeatherFlags.AiBriefing)
          .distinctUntilChanged()
          .map { WeatherIntent.AiBriefingFlagChanged(it) }
    },
  )

  source(
    object : EventSource<WeatherIntent> {
      override val name: String = "flag_five_day"
      override val mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(5_000L)
      override fun observe(): Flow<WeatherIntent> =
        ports.featureFlags.observeFlag(WeatherFlags.FiveDayForecast)
          .distinctUntilChanged()
          .map { WeatherIntent.FiveDayFlagChanged(it) }
    },
  )

  source(
    object : EventSource<WeatherIntent> {
      override val name: String = "experiment_hero_layout"
      override val mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(5_000L)
      override fun observe(): Flow<WeatherIntent> =
        ports.experiments.observe(WeatherExperiments.HeroLayout, trackExposure = true)
          .map { it.variant }
          .distinctUntilChanged()
          .map { WeatherIntent.HeroVariantChanged(it) }
    },
  )

  source(
    object : EventSource<WeatherIntent> {
      override val name: String = "session"
      override val mode: SubscriptionMode = SubscriptionMode.WhileSubscribed(5_000L)
      override fun observe(): Flow<WeatherIntent> =
        ports.sessionProvider.session
          .map { (it as? EkamSession.Authenticated)?.displayName }
          .distinctUntilChanged()
          .map { WeatherIntent.SessionChanged(it) }
    },
  )

  on<WeatherIntent.AiBriefingFlagChanged> { change ->
    reduce { copy(aiBriefingEnabled = change.enabled) }
  }

  on<WeatherIntent.FiveDayFlagChanged> { change ->
    reduce { copy(fiveDayForecastEnabled = change.enabled) }
  }

  on<WeatherIntent.HeroVariantChanged> { change ->
    reduce { copy(heroVariant = change.variant) }
  }

  on<WeatherIntent.SessionChanged> { change ->
    reduce { copy(sessionDisplayName = change.displayName) }
  }
}
