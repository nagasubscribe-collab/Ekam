package com.example.ekamweather.presentation

import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.RetryPolicy
import com.ekam.mvi.core.TransitionScope
import com.ekam.mvi.platform.ReviewPromptResult
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.domain.parseTemperatureUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val WeatherFetchRetryPolicy = RetryPolicy(
  maxAttempts = 2,
  initialDelayMs = 250L,
  backoffMultiplier = 2.0,
)

/**
 * Registers forecast loading, debounced city search, city selection, connectivity-triggered
 * refresh, and day-detail navigation handlers.
 */
internal fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.registerForecastHandlers(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
  searchDebounceMs: Long = 250L,
) {
  fun TransitionScope<WeatherState, WeatherIntent, WeatherEffect>.scheduleWeatherFetch(
    city: WeatherCity,
  ) {
    runAsync(
      key = "weather_fetch",
      policy = ConcurrencyPolicy.Latest,
      retryPolicy = WeatherFetchRetryPolicy,
      onFailure = { failure ->
        ports.logger.w(WEATHER_LOG_TAG, "Forecast fetch failed for ${city.name}", failure)
        ports.crashReporter.recordException(failure, mapOf("city" to city.name, "op" to "fetchWeather"))
        WeatherIntent.WeatherLoadFailed(failure.message ?: "Unable to fetch weather")
      },
    ) {
      ports.logger.d(WEATHER_LOG_TAG, "Fetching Open-Meteo forecast for ${city.displayName}")
      val report = repository.fetchWeather(city)
      send(WeatherIntent.WeatherLoaded(report))
    }
  }

  on<WeatherIntent.LoadCurrent> {
    reduce { copy(isLoading = true, errorMessage = null) }
    // Port 7 (Key-Value Store): restore durable preferences alongside initial forecast fetch.
    runAsync(key = "restore_prefs", policy = ConcurrencyPolicy.Drop) {
      val restoredUnit = parseTemperatureUnit(ports.keyValueStore.getString(PREF_UNIT_KEY, ""))
      val bgSync = ports.keyValueStore.getBoolean(PREF_BG_SYNC_KEY, false)
      send(WeatherIntent.PreferencesRestored(unit = restoredUnit, backgroundSyncEnabled = bgSync))
    }
    scheduleWeatherFetch(state.selectedCity)
  }

  on<WeatherIntent.Refresh> {
    reduce { copy(isLoading = true, errorMessage = null) }
    scheduleWeatherFetch(state.selectedCity)
  }

  on<WeatherIntent.SearchQueryChanged> { intent ->
    val query = intent.query
    val trimmed = query.trim()
    if (trimmed.length < 2) {
      reduce { copy(searchQuery = query, searchResults = emptyList(), isSearching = false) }
    } else {
      reduce { copy(searchQuery = query, isSearching = true) }
      runAsync(key = "city_search", policy = ConcurrencyPolicy.Latest) {
        if (searchDebounceMs > 0L) delay(searchDebounceMs)
        try {
          val matches = repository.searchCities(trimmed)
          send(WeatherIntent.SearchResultsLoaded(query = trimmed, results = matches))
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          ports.logger.w(WEATHER_LOG_TAG, "City search failed for '$trimmed'", failure)
          send(WeatherIntent.SearchFailed(failure.message ?: "City search failed"))
        }
      }
    }
  }

  on<WeatherIntent.ClearSearch> {
    reduce { copy(searchQuery = "", searchResults = emptyList(), isSearching = false) }
  }

  on<WeatherIntent.SelectCity> { intent ->
    reduce {
      copy(
        selectedCity = intent.city,
        searchQuery = "",
        searchResults = emptyList(),
        isSearching = false,
        isLoading = true,
        aiTip = null,
        errorMessage = null,
      )
    }
    scheduleWeatherFetch(intent.city)
    // Port 13 (Throttled In-App Review): record positive city-exploration milestone.
    runAsync(key = "app_review_check", policy = ConcurrencyPolicy.Sequential) {
      val result = ports.appReviewer.recordQualifyingAction("weather_city_explored")
      val label = when (result) {
        is ReviewPromptResult.Triggered -> "Review prompt triggered (${result.totalQualifyingActions} actions)"
        is ReviewPromptResult.ThrottledMinActions ->
          "Review progress: ${result.currentActions}/${result.requiredActions} cities"
        is ReviewPromptResult.ThrottledCooldown ->
          "Review cooldown (${result.remainingHours}h remaining)"
      }
      send(WeatherIntent.ReviewEvaluated(label))
    }
  }

  // Port 11 (Navigator): emit one-shot navigation effect handled by ComposeEkamNavigator.
  on<WeatherIntent.OpenDayDetail> { intent ->
    effect(WeatherEffect.NavigateToDay(intent.dateIso))
  }

  on<WeatherIntent.SearchResultsLoaded> { result ->
    if (state.searchQuery.trim() == result.query) {
      reduce { copy(searchResults = result.results, isSearching = false) }
    } else {
      reduce { copy(isSearching = false) }
    }
  }

  on<WeatherIntent.SearchFailed> { failure ->
    reduce { copy(isSearching = false, searchResults = emptyList()) }
    effect(WeatherEffect.ShowMessage(failure.message))
  }

  on<WeatherIntent.WeatherLoaded> { result ->
    reduce { copy(report = result.report, isLoading = false, errorMessage = null) }
  }

  on<WeatherIntent.WeatherLoadFailed> { failure ->
    reduce { copy(isLoading = false, errorMessage = failure.message) }
    effect(WeatherEffect.ShowMessage(failure.message))
  }

  on<WeatherIntent.ConnectivityChanged> { change ->
    val wasOffline = state.isOffline
    reduce { copy(isOffline = change.isOffline) }
    if (wasOffline && !change.isOffline) {
      scheduleWeatherFetch(state.selectedCity)
    }
  }

  on<WeatherIntent.ReviewEvaluated> { eval ->
    reduce { copy(reviewStatusLabel = eval.label) }
  }
}
