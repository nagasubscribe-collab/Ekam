package com.example.ekamweather.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.platform.createAppUpdateChildStore
import com.example.ekamweather.domain.WeatherRepository
import kotlinx.coroutines.CoroutineScope

internal const val PREF_UNIT_KEY = "weather_temperature_unit"
internal const val PREF_BG_SYNC_KEY = "weather_bg_sync_enabled"
internal const val WEATHER_LOG_TAG = "WeatherStore"

/**
 * Composes the Weather feature store from focused [com.ekam.mvi.core.EkamStoreBuilder] extensions:
 * - [registerWeatherEventSources] — declarative platform [com.ekam.mvi.core.EventSource] streams
 * - [registerForecastHandlers] — forecast loading, debounced city search, and connectivity refresh
 * - [registerPreferencesAndAiHandlers] — durable preferences, background sync, and on-device AI
 * - [registerPlatformControlHandlers] — QA/session controls and OWNED in-app update child store
 */
fun createWeatherStore(
  parentScope: CoroutineScope,
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
  initialState: WeatherState = WeatherState(),
  persistence: StatePersistence<WeatherState>? = null,
  searchDebounceMs: Long = 250L,
  autoCheckUpdates: Boolean = false,
): EkamStore<WeatherState, WeatherIntent, WeatherEffect> {
  val updateChild = createAppUpdateChildStore(
    updater = ports.appUpdater,
    scope = parentScope,
    autoCheck = autoCheckUpdates,
    runtime = ports.runtime,
  )
  return ekamStore<WeatherState, WeatherIntent, WeatherEffect>(
    name = "WeatherStore",
    initialState = initialState,
    scope = parentScope,
    runtime = ports.runtime,
  ) {
    persistence?.let { persist(it) }
    registerWeatherEventSources(ports)
    registerForecastHandlers(
      repository = repository,
      ports = ports,
      searchDebounceMs = searchDebounceMs,
    )
    registerPreferencesAndAiHandlers(ports)
    registerPlatformControlHandlers(
      ports = ports,
      updateChild = updateChild,
    )
  }
}

class WeatherViewModel(
  repository: WeatherRepository,
  val ports: WeatherPlatformPorts,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  val store: EkamStore<WeatherState, WeatherIntent, WeatherEffect> = createWeatherStore(
    parentScope = viewModelScope,
    repository = repository,
    ports = ports,
    persistence = savedStateHandle.persist(
      saver = WeatherStateSaver,
      dispatcher = ports.runtime.dispatchers.main,
    ),
    autoCheckUpdates = true,
  )

  init {
    ports.analytics.trackScreen("WeatherHome")
    store.dispatch(WeatherIntent.LoadCurrent)
  }

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}
