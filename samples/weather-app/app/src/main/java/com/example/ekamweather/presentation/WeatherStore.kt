package com.example.ekamweather.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ekam.mvi.android.persist
import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.core.EventSource
import com.ekam.mvi.core.RetryPolicy
import com.ekam.mvi.core.StatePersistence
import com.ekam.mvi.core.SubscriptionMode
import com.ekam.mvi.core.TransitionScope
import com.ekam.mvi.core.ekamStore
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.ConnectivityStatus
import com.ekam.mvi.platform.EkamSession
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.OnDevicePromptRequest
import com.ekam.mvi.platform.ReviewPromptResult
import com.ekam.mvi.platform.UpdateAvailability
import com.ekam.mvi.platform.UpdateMode
import com.ekam.mvi.platform.UpdateProgress
import com.ekam.mvi.platform.createAppUpdateChildStore
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.domain.describeWmoWeatherCode
import com.example.ekamweather.domain.formatTemperature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val PREF_UNIT_KEY = "weather_temperature_unit"
private const val PREF_BG_SYNC_KEY = "weather_bg_sync_enabled"
private const val BG_SYNC_WORK_NAME = "weather_periodic_sync"
private const val LOG_TAG = "WeatherStore"

private val WeatherFetchRetryPolicy = RetryPolicy(
  maxAttempts = 2,
  initialDelayMs = 250L,
  backoffMultiplier = 2.0,
)

private fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.weatherHandlers(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
  updateChild: EkamStore<AppUpdateContract.State, AppUpdateContract.Intent, AppUpdateContract.Effect>,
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
        ports.logger.w(LOG_TAG, "Forecast fetch failed for ${city.name}", failure)
        ports.crashReporter.recordException(failure, mapOf("city" to city.name, "op" to "fetchWeather"))
        WeatherIntent.WeatherLoadFailed(failure.message ?: "Unable to fetch weather")
      },
    ) {
      ports.logger.d(LOG_TAG, "Fetching Open-Meteo forecast for ${city.displayName}")
      val report = repository.fetchWeather(city)
      send(WeatherIntent.WeatherLoaded(report))
    }
  }

  // Port 10 (Connectivity), Port 8 (Feature Flags), Port 9 (Experiments), Port 5 (Session)
  // wired declaratively via Ekam 1.0 EventSources.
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

  // Port 12 (In-App Updates) composed via ADR-013 OWNED child store.
  child(
    child = updateChild,
    ownership = ChildStoreOwnership.OWNED,
    mapStateToParentIntent = { childState ->
      val available = (childState.availability as? UpdateAvailability.Available)
        ?.takeIf { !childState.dismissed && childState.progress !is UpdateProgress.Installed }
        ?.versionName
      val percent = (childState.progress as? UpdateProgress.Downloading)?.percent
      val ready = childState.progress is UpdateProgress.DownloadedReadyToInstall
      WeatherIntent.UpdateChildChanged(
        availableVersion = available,
        progressPercent = percent,
        readyToInstall = ready,
      )
    },
    mapEffectToParentIntent = { childEffect ->
      when (childEffect) {
        is AppUpdateContract.Effect.UpdateInstalled ->
          WeatherIntent.UpdateCompleted(childEffect.versionName)
      }
    },
  )

  on<WeatherIntent.LoadCurrent> {
    reduce { copy(isLoading = true, errorMessage = null) }
    // Port 7 (Key-Value Store): restore durable preferences alongside initial forecast fetch.
    runAsync(key = "restore_prefs", policy = ConcurrencyPolicy.Drop) {
      val unitName = ports.keyValueStore.getString(PREF_UNIT_KEY, "")
      val restoredUnit = unitName.takeIf { it.isNotBlank() }
        ?.let { runCatching { TemperatureUnit.valueOf(it) }.getOrNull() }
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
          ports.logger.w(LOG_TAG, "City search failed for '$trimmed'", failure)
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

  on<WeatherIntent.ToggleUnit> {
    val nextUnit = when (state.unit) {
      TemperatureUnit.Celsius -> TemperatureUnit.Fahrenheit
      TemperatureUnit.Fahrenheit -> TemperatureUnit.Celsius
    }
    reduce { copy(unit = nextUnit) }
    // Port 7 (Key-Value Store): persist durable unit preference.
    runAsync(key = "save_unit", policy = ConcurrencyPolicy.Latest) {
      ports.keyValueStore.putString(PREF_UNIT_KEY, nextUnit.name)
    }
  }

  // Port 15 (On-Device AI): generate private local outfit & commute briefing.
  on<WeatherIntent.GenerateAiTip> {
    val report = state.report
    if (report == null) {
      effect(WeatherEffect.ShowMessage("Load a forecast first"))
    } else {
      val unit = state.unit
      reduce { copy(isGeneratingAiTip = true) }
      runAsync(key = "weather_ai_tip", policy = ConcurrencyPolicy.Latest) {
        val tempLabel = formatTemperature(report.temperatureC, unit)
        val condition = describeWmoWeatherCode(report.weatherCode)
        val prompt = "Give a concise 1-sentence outfit and commute tip for ${report.city.name}: " +
          "$tempLabel, $condition, wind ${report.windSpeedKmh} km/h, humidity ${report.humidityPercent}%."
        when (val result = ports.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
          is EkamResult.Success ->
            send(WeatherIntent.AiTipLoaded(result.value.text, result.value.engineName))
          is EkamResult.Failure ->
            send(WeatherIntent.AiTipFailed(result.error.message))
        }
      }
    }
  }

  // Port 5 (Session Provider): toggle Guest <-> Authenticated session.
  on<WeatherIntent.ToggleSession> {
    val signedIn = state.sessionDisplayName != null
    runAsync(key = "toggle_session", policy = ConcurrencyPolicy.Drop) {
      if (signedIn) {
        ports.sessionProvider.signOut()
      } else {
        ports.sessionProvider.signInDemoUser(displayName = "Maya Lin", email = "maya@ekamweather.dev")
      }
    }
  }

  // Port 14 (Background Work Scheduler): schedule or cancel periodic weather sync.
  on<WeatherIntent.ToggleBackgroundSync> {
    val nextEnabled = !state.backgroundSyncEnabled
    val cityName = state.selectedCity.name
    reduce { copy(backgroundSyncEnabled = nextEnabled) }
    runAsync(key = "toggle_bg_sync", policy = ConcurrencyPolicy.Latest) {
      ports.keyValueStore.putBoolean(PREF_BG_SYNC_KEY, nextEnabled)
      if (nextEnabled) {
        ports.workScheduler.enqueueUnique(
          EkamWorkRequest(
            uniqueName = BG_SYNC_WORK_NAME,
            taskType = "weather_forecast_sync",
            payload = mapOf("city" to cityName),
            requiresNetwork = true,
          ),
        )
        ports.logger.i(LOG_TAG, "Enqueued background weather sync for $cityName")
      } else {
        ports.workScheduler.cancel(BG_SYNC_WORK_NAME)
        ports.logger.i(LOG_TAG, "Cancelled background weather sync")
      }
    }
    effect(
      WeatherEffect.ShowMessage(
        if (nextEnabled) "Background sync scheduled for $cityName" else "Background sync cancelled",
      ),
    )
  }

  // Port 8 (Feature Flags): live QA override toggle.
  on<WeatherIntent.SetFeatureFlag> { intent ->
    runAsync(key = "flag_${intent.key}", policy = ConcurrencyPolicy.Latest) {
      ports.featureFlags.setOverride(intent.key, intent.enabled)
    }
  }

  // Port 10 (Connectivity): toggle simulated offline mode.
  on<WeatherIntent.ToggleSimulatedOffline> {
    val nextOffline = !state.isOffline
    runAsync(key = "toggle_offline", policy = ConcurrencyPolicy.Latest) {
      ports.connectivity.setSimulatedOffline(nextOffline)
    }
  }

  // Port 9 (Experiments): cycle forced A/B variant override.
  on<WeatherIntent.CycleHeroVariant> {
    val nextVariant = when (state.heroVariant) {
      WeatherHeroVariant.Detailed -> WeatherHeroVariant.Compact
      WeatherHeroVariant.Compact -> WeatherHeroVariant.Detailed
    }
    runAsync(key = "cycle_experiment", policy = ConcurrencyPolicy.Latest) {
      ports.experiments.forceVariant(WeatherExperiments.HeroLayout, nextVariant)
    }
  }

  on<WeatherIntent.SetPortsSheetOpen> { intent ->
    reduce { copy(portsSheetOpen = intent.open) }
  }

  // Port 11 (Navigator): emit one-shot navigation effect handled by ComposeEkamNavigator.
  on<WeatherIntent.OpenDayDetail> { intent ->
    effect(WeatherEffect.NavigateToDay(intent.dateIso))
  }

  // Port 12 (In-App Updates): delegate to OWNED child store.
  on<WeatherIntent.StartAppUpdate> {
    updateChild.dispatch(AppUpdateContract.Intent.StartUpdate(UpdateMode.Flexible))
  }
  on<WeatherIntent.CompleteAppUpdate> {
    updateChild.dispatch(AppUpdateContract.Intent.CompleteInstall)
  }
  on<WeatherIntent.DismissUpdateBanner> {
    updateChild.dispatch(AppUpdateContract.Intent.DismissBanner)
  }

  // Internal result handlers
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

  on<WeatherIntent.PreferencesRestored> { restored ->
    reduce {
      copy(
        unit = restored.unit ?: unit,
        backgroundSyncEnabled = restored.backgroundSyncEnabled,
      )
    }
  }

  on<WeatherIntent.ConnectivityChanged> { change ->
    val wasOffline = state.isOffline
    reduce { copy(isOffline = change.isOffline) }
    if (wasOffline && !change.isOffline) {
      scheduleWeatherFetch(state.selectedCity)
    }
  }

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

  on<WeatherIntent.AiTipLoaded> { loaded ->
    reduce { copy(aiTip = loaded.tip, aiTipEngine = loaded.engineName, isGeneratingAiTip = false) }
  }

  on<WeatherIntent.AiTipFailed> { failure ->
    reduce { copy(isGeneratingAiTip = false) }
    effect(WeatherEffect.ShowMessage(failure.message))
  }

  on<WeatherIntent.ReviewEvaluated> { eval ->
    reduce { copy(reviewStatusLabel = eval.label) }
  }

  on<WeatherIntent.UpdateChildChanged> { update ->
    reduce {
      copy(
        updateAvailableVersion = update.availableVersion,
        updateProgressPercent = update.progressPercent,
        updateReadyToInstall = update.readyToInstall,
      )
    }
  }

  on<WeatherIntent.UpdateCompleted> { done ->
    reduce { copy(updateAvailableVersion = null, updateProgressPercent = null, updateReadyToInstall = false) }
    effect(WeatherEffect.ShowMessage("Updated to ${done.versionName}"))
  }
}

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
    weatherHandlers(
      repository = repository,
      ports = ports,
      updateChild = updateChild,
      searchDebounceMs = searchDebounceMs,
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
