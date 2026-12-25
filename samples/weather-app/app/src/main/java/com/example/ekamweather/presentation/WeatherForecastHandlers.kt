package com.example.ekamweather.presentation

import com.ekam.mvi.core.HandlerScope
import com.ekam.mvi.core.StoreBuilder
import com.ekam.mvi.core.TaskMode
import com.ekam.mvi.core.TaskRetryPolicy
import com.ekam.mvi.platform.ReviewPromptResult
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.domain.parseTemperatureUnit
import kotlin.time.Duration.Companion.milliseconds

private val WeatherFetchRetryPolicy = TaskRetryPolicy(
  maxAttempts = 2,
  initialDelay = 250.milliseconds,
  backoffMultiplier = 2.0,
)

internal fun HandlerScope<WeatherState, WeatherAction, WeatherEvent>.scheduleWeatherFetch(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
  city: WeatherCity,
) {
  task(
    key = "weather_fetch",
    mode = TaskMode.Latest,
    retry = WeatherFetchRetryPolicy,
    onError = { failure ->
      ports.logger.w(WEATHER_LOG_TAG, "Forecast fetch failed for ${city.name}", failure)
      ports.crashReporter.recordException(failure, mapOf("city" to city.name, "op" to "fetchWeather"))
      val message = failure.message ?: "Unable to fetch weather"
      update { copy(isLoading = false, errorMessage = message) }
      emitEvent(WeatherEvent.ShowMessage(message))
    },
  ) {
    ports.logger.d(WEATHER_LOG_TAG, "Fetching Open-Meteo forecast for ${city.displayName}")
    val report = repository.fetchWeather(city)
    update { copy(report = report, isLoading = false, errorMessage = null) }
  }
}

/**
 * Registers forecast loading, debounced city search, city selection, and day-detail navigation.
 */
internal fun StoreBuilder<WeatherState, WeatherAction, WeatherEvent>.registerForecastHandlers(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
  searchDebounceMs: Long = 250L,
) {
  on<WeatherAction.LoadCurrent> {
    update { copy(isLoading = true, errorMessage = null) }
    // Port 7 (Key-Value Store): restore durable preferences alongside initial forecast fetch.
    task(key = "restore_prefs", mode = TaskMode.Drop) {
      val restoredUnit = parseTemperatureUnit(ports.keyValueStore.getString(PREF_UNIT_KEY, ""))
      val bgSync = ports.keyValueStore.getBoolean(PREF_BG_SYNC_KEY, false)
      update {
        copy(
          unit = restoredUnit ?: unit,
          backgroundSyncEnabled = bgSync,
        )
      }
    }
    scheduleWeatherFetch(repository, ports, currentState.selectedCity)
  }

  on<WeatherAction.Refresh> {
    update { copy(isLoading = true, errorMessage = null) }
    scheduleWeatherFetch(repository, ports, currentState.selectedCity)
  }

  on<WeatherAction.SearchQueryChanged> { action ->
    val query = action.query
    val trimmed = query.trim()
    if (trimmed.length < 2) {
      update { copy(searchQuery = query, searchResults = emptyList(), isSearching = false) }
    } else {
      update { copy(searchQuery = query, isSearching = true) }
      task(
        key = "city_search",
        mode = TaskMode.Latest,
        debounce = searchDebounceMs.milliseconds,
        onError = { failure ->
          ports.logger.w(WEATHER_LOG_TAG, "City search failed for '$trimmed'", failure)
          val message = failure.message ?: "City search failed"
          update { copy(isSearching = false, searchResults = emptyList()) }
          emitEvent(WeatherEvent.ShowMessage(message))
        },
      ) {
        val matches = repository.searchCities(trimmed)
        update {
          if (searchQuery.trim() == trimmed) {
            copy(searchResults = matches, isSearching = false)
          } else {
            copy(isSearching = false)
          }
        }
      }
    }
  }

  on<WeatherAction.ClearSearch> {
    update { copy(searchQuery = "", searchResults = emptyList(), isSearching = false) }
  }

  on<WeatherAction.SelectCity> { action ->
    update {
      copy(
        selectedCity = action.city,
        searchQuery = "",
        searchResults = emptyList(),
        isSearching = false,
        isLoading = true,
        aiTip = null,
        errorMessage = null,
      )
    }
    scheduleWeatherFetch(repository, ports, action.city)
    // Port 13 (Throttled In-App Review): record positive city-exploration milestone.
    task(key = "app_review_check", mode = TaskMode.Sequential) {
      val result = ports.appReviewer.recordQualifyingAction("weather_city_explored")
      val label = when (result) {
        is ReviewPromptResult.Triggered -> "Review prompt triggered (${result.totalQualifyingActions} actions)"
        is ReviewPromptResult.ThrottledMinActions ->
          "Review progress: ${result.currentActions}/${result.requiredActions} cities"
        is ReviewPromptResult.ThrottledCooldown ->
          "Review cooldown (${result.remainingHours}h remaining)"
      }
      update { copy(reviewStatusLabel = label) }
    }
  }

  // Port 11 (Navigator): emit one-shot navigation event handled by ComposeEkamNavigator.
  on<WeatherAction.OpenDayDetail> { action ->
    emitEvent(WeatherEvent.NavigateToDay(action.dateIso))
  }
}
