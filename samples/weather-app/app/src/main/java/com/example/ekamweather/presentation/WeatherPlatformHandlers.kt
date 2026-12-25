package com.example.ekamweather.presentation

import com.ekam.mvi.core.ChildStoreOwnership
import com.ekam.mvi.core.ConcurrencyPolicy
import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.EkamStoreBuilder
import com.ekam.mvi.platform.AppUpdateContract
import com.ekam.mvi.platform.EkamWorkRequest
import com.ekam.mvi.platform.OnDevicePromptRequest
import com.ekam.mvi.platform.UpdateAvailability
import com.ekam.mvi.platform.UpdateMode
import com.ekam.mvi.platform.UpdateProgress
import com.example.ekamweather.domain.buildWeatherBriefingPrompt
import com.example.ekamweather.domain.nextTemperatureUnit

private const val BG_SYNC_WORK_NAME = "weather_periodic_sync"

/**
 * Registers user preference persistence, periodic background sync, and private on-device AI
 * outfit/commute briefing handlers.
 */
internal fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.registerPreferencesAndAiHandlers(
  ports: WeatherPlatformPorts,
) {
  on<WeatherIntent.ToggleUnit> {
    val nextUnit = nextTemperatureUnit(state.unit)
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
      val prompt = buildWeatherBriefingPrompt(report, state.unit)
      reduce { copy(isGeneratingAiTip = true) }
      runAsync(key = "weather_ai_tip", policy = ConcurrencyPolicy.Latest) {
        when (val result = ports.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
          is EkamResult.Success ->
            send(WeatherIntent.AiTipLoaded(result.value.text, result.value.engineName))
          is EkamResult.Failure ->
            send(WeatherIntent.AiTipFailed(result.error.message))
        }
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
        ports.logger.i(WEATHER_LOG_TAG, "Enqueued background weather sync for $cityName")
      } else {
        ports.workScheduler.cancel(BG_SYNC_WORK_NAME)
        ports.logger.i(WEATHER_LOG_TAG, "Cancelled background weather sync")
      }
    }
    effect(
      WeatherEffect.ShowMessage(
        if (nextEnabled) "Background sync scheduled for $cityName" else "Background sync cancelled",
      ),
    )
  }

  on<WeatherIntent.PreferencesRestored> { restored ->
    reduce {
      copy(
        unit = restored.unit ?: unit,
        backgroundSyncEnabled = restored.backgroundSyncEnabled,
      )
    }
  }

  on<WeatherIntent.AiTipLoaded> { loaded ->
    reduce { copy(aiTip = loaded.tip, aiTipEngine = loaded.engineName, isGeneratingAiTip = false) }
  }

  on<WeatherIntent.AiTipFailed> { failure ->
    reduce { copy(isGeneratingAiTip = false) }
    effect(WeatherEffect.ShowMessage(failure.message))
  }
}

/**
 * Registers session/QA override controls and composes the OWNED in-app update child store
 * (ADR-013).
 */
internal fun EkamStoreBuilder<WeatherState, WeatherIntent, WeatherEffect>.registerPlatformControlHandlers(
  ports: WeatherPlatformPorts,
  updateChild: EkamStore<AppUpdateContract.State, AppUpdateContract.Intent, AppUpdateContract.Effect>,
) {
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
