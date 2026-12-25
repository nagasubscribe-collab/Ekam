package com.example.ekamweather.presentation

import com.ekam.mvi.core.ObserveMode
import com.ekam.mvi.core.StoreBuilder
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamSession
import com.example.ekamweather.domain.WeatherRepository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Duration.Companion.seconds

/**
 * Wires declarative Ekam `observe(...)` streams (Connectivity, Feature Flags, Experiments,
 * Session) directly into state updates.
 */
internal fun StoreBuilder<WeatherState, WeatherAction, WeatherEvent>.registerWeatherStreams(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
) {
  val mode = ObserveMode.WhileSubscribed(5.seconds)

  observe(
    flow = ports.connectivity.status.map { it is ConnectivityStatus.Offline }.distinctUntilChanged(),
    name = "connectivity",
    mode = mode,
  ) { isOffline ->
    val wasOffline = currentState.isOffline
    update { copy(isOffline = isOffline) }
    if (wasOffline && !isOffline) {
      scheduleWeatherFetch(repository, ports, currentState.selectedCity)
    }
  }

  observe(
    flow = ports.featureFlags.observeFlag(WeatherFlags.AiBriefing).distinctUntilChanged(),
    name = "flag_ai_briefing",
    mode = mode,
  ) { enabled ->
    update { copy(aiBriefingEnabled = enabled) }
  }

  observe(
    flow = ports.featureFlags.observeFlag(WeatherFlags.FiveDayForecast).distinctUntilChanged(),
    name = "flag_five_day",
    mode = mode,
  ) { enabled ->
    update { copy(fiveDayForecastEnabled = enabled) }
  }

  observe(
    flow = ports.experiments.observe(WeatherExperiments.HeroLayout, trackExposure = true)
      .map { it.variant }
      .distinctUntilChanged(),
    name = "experiment_hero_layout",
    mode = mode,
  ) { variant ->
    update { copy(heroVariant = variant) }
  }

  observe(
    flow = ports.sessionProvider.session
      .map { (it as? EkamSession.Authenticated)?.displayName }
      .distinctUntilChanged(),
    name = "session",
    mode = mode,
  ) { displayName ->
    update { copy(sessionDisplayName = displayName) }
  }
}
