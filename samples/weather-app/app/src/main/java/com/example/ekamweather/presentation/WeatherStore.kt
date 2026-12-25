package com.example.ekamweather.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.createStore
import com.ekam.mvi.platform.createAppUpdateChildStore
import com.example.ekamweather.domain.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

internal const val PREF_UNIT_KEY = "weather_temperature_unit"
internal const val PREF_BG_SYNC_KEY = "weather_bg_sync_enabled"
internal const val WEATHER_LOG_TAG = "WeatherStore"

/**
 * Standalone Weather store factory composed from focused [com.ekam.mvi.core.StoreBuilder] extensions:
 * - [registerWeatherStreams] — declarative platform `observe(...)` streams
 * - [registerForecastHandlers] — forecast loading, debounced city search, and day-detail navigation
 * - [registerPreferencesAndAiHandlers] — durable preferences, background sync, and on-device AI
 * - [registerPlatformControlHandlers] — QA/session controls and owned in-app update child store
 */
class WeatherStore(
  private val repository: WeatherRepository,
  private val ports: WeatherPlatformPorts,
) {
  fun create(
    scope: CoroutineScope,
    initialState: WeatherState = WeatherState(),
    persistence: StatePersistence<WeatherState>? = null,
    searchDebounceMs: Long = 250L,
    autoCheckUpdates: Boolean = false,
  ): EkamStore<WeatherState, WeatherAction, WeatherEvent> {
    val updateChild = createAppUpdateChildStore(
      updater = ports.appUpdater,
      scope = scope,
      autoCheck = autoCheckUpdates,
      runtime = ports.runtime,
    )
    return createStore(
      name = "WeatherStore",
      initialState = initialState,
      scope = scope,
      runtime = ports.runtime,
      persistence = persistence,
      onClose = { updateChild.close() },
    ) {
      registerWeatherStreams(repository = repository, ports = ports)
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
}

/** Thin Android ViewModel host owning [viewModelScope], SavedStateHandle persistence, and store cleanup. */
class WeatherViewModel(
  weatherStore: WeatherStore,
  val ports: WeatherPlatformPorts,
  savedStateHandle: SavedStateHandle,
) : ViewModel() {
  private val store = weatherStore.create(
    scope = viewModelScope,
    persistence = savedStateHandle.persist(
      saver = WeatherStateSaver,
      dispatcher = ports.runtime.dispatchers.main,
    ),
    autoCheckUpdates = true,
  )

  val state: StateFlow<WeatherState> = store.state
  val events: Flow<WeatherEvent> = store.events

  init {
    ports.analytics.trackScreen("WeatherHome")
    store.dispatch(WeatherAction.LoadCurrent)
  }

  fun onAction(action: WeatherAction) {
    store.dispatch(action)
  }

  override fun onCleared() {
    store.close()
    super.onCleared()
  }
}
