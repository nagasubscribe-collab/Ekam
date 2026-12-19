package com.example.ekamweather.presentation

import androidx.lifecycle.SavedStateHandle
import com.ekam.mvi.android.EkamViewModel
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.DefaultEkamDispatchers
import com.ekam.mvi.core.EkamDispatchers
import com.ekam.mvi.core.EkamRuntime
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.RetryPolicy
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.core.TransitionScope
import com.ekam.mvi.core.ekamStore
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

private val WeatherFetchRetryPolicy = RetryPolicy(
  maxAttempts = 2,
  initialDelayMs = 250L,
  backoffMultiplier = 2.0,
)

private fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.weatherHandlers(
  repository: WeatherRepository,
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
        WeatherIntent.WeatherLoadFailed(failure.message ?: "Unable to fetch weather")
      },
    ) {
      val report = repository.fetchWeather(city)
      send(WeatherIntent.WeatherLoaded(report))
    }
  }

  on<WeatherIntent.LoadCurrent> {
    reduce { copy(isLoading = true, errorMessage = null) }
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
        errorMessage = null,
      )
    }
    scheduleWeatherFetch(intent.city)
  }

  on<WeatherIntent.ToggleUnit> {
    val nextUnit = when (state.unit) {
      TemperatureUnit.Celsius -> TemperatureUnit.Fahrenheit
      TemperatureUnit.Fahrenheit -> TemperatureUnit.Celsius
    }
    reduce { copy(unit = nextUnit) }
  }

  on<WeatherIntent.SearchResultsLoaded> { result ->
    // Ignore stale results if the user already cleared or edited the search query.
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
}

fun createWeatherStore(
  parentScope: CoroutineScope,
  repository: WeatherRepository,
  dispatchers: EkamDispatchers = DefaultEkamDispatchers,
  initialState: WeatherState = WeatherState(),
  searchDebounceMs: Long = 250L,
): EkamStore<WeatherState, WeatherIntent, WeatherEffect> =
  ekamStore<WeatherState, WeatherIntent, WeatherEffect>(
    name = "WeatherStore",
    initialState = initialState,
    scope = parentScope,
    runtime = EkamRuntime(dispatchers = dispatchers, clock = SystemEkamClock),
  ) {
    weatherHandlers(repository = repository, searchDebounceMs = searchDebounceMs)
  }

class WeatherViewModel(
  repository: WeatherRepository,
  savedStateHandle: SavedStateHandle,
) : EkamViewModel<WeatherState, WeatherIntent, WeatherEffect>(
  storeName = "WeatherStore",
  defaultInitialState = WeatherState(),
  savedStateHandle = savedStateHandle,
  stateSaver = WeatherStateSaver,
  runtime = EkamRuntime(dispatchers = DefaultEkamDispatchers, clock = SystemEkamClock),
  block = { weatherHandlers(repository = repository) },
) {
  init {
    store.dispatch(WeatherIntent.LoadCurrent)
  }
}
