package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamResult
import com.ekam.mvi.core.EkamStore
import com.ekam.mvi.core.StoreBuilder
import com.ekam.mvi.core.TaskMode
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
internal fun StoreBuilder<WeatherState, WeatherAction, WeatherEvent>.registerPreferencesAndAiHandlers(
  ports: WeatherPlatformPorts,
) {
  on<WeatherAction.ToggleUnit> {
    val nextUnit = nextTemperatureUnit(currentState.unit)
    update { copy(unit = nextUnit) }
    // Port 7 (Key-Value Store): persist durable unit preference.
    task(key = "save_unit", mode = TaskMode.Latest) {
      ports.keyValueStore.putString(PREF_UNIT_KEY, nextUnit.name)
    }
  }

  // Port 15 (On-Device AI): generate private local outfit & commute briefing.
  on<WeatherAction.GenerateAiTip> {
    val report = currentState.report
    if (report == null) {
      emitEvent(WeatherEvent.ShowMessage("Load a forecast first"))
    } else {
      val prompt = buildWeatherBriefingPrompt(report, currentState.unit)
      update { copy(isGeneratingAiTip = true) }
      task(key = "weather_ai_tip", mode = TaskMode.Latest) {
        when (val result = ports.onDeviceAi.generateText(OnDevicePromptRequest(prompt = prompt))) {
          is EkamResult.Success -> update {
            copy(
              aiTip = result.value.text,
              aiTipEngine = result.value.engineName,
              isGeneratingAiTip = false,
            )
          }
          is EkamResult.Failure -> {
            update { copy(isGeneratingAiTip = false) }
            emitEvent(WeatherEvent.ShowMessage(result.error.message))
          }
        }
      }
    }
  }

  // Port 14 (Background Work Scheduler): schedule or cancel periodic weather sync.
  on<WeatherAction.ToggleBackgroundSync> {
    val nextEnabled = !currentState.backgroundSyncEnabled
    val cityName = currentState.selectedCity.name
    update { copy(backgroundSyncEnabled = nextEnabled) }
    task(key = "toggle_bg_sync", mode = TaskMode.Latest) {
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
    emitEvent(
      WeatherEvent.ShowMessage(
        if (nextEnabled) "Background sync scheduled for $cityName" else "Background sync cancelled",
      ),
    )
  }
}

/**
 * Registers session/QA override controls and composes the owned in-app update child store
 * via `observe(child.state)` and `observe(child.events)`.
 */
internal fun StoreBuilder<WeatherState, WeatherAction, WeatherEvent>.registerPlatformControlHandlers(
  ports: WeatherPlatformPorts,
  updateChild: EkamStore<AppUpdateContract.State, AppUpdateContract.Intent, AppUpdateContract.Effect>,
) {
  observe(updateChild.state, name = "app_update_state") { childState ->
    val available = (childState.availability as? UpdateAvailability.Available)
      ?.takeIf { !childState.dismissed && childState.progress !is UpdateProgress.Installed }
      ?.versionName
    val percent = (childState.progress as? UpdateProgress.Downloading)?.percent
    val ready = childState.progress is UpdateProgress.DownloadedReadyToInstall
    update {
      copy(
        updateAvailableVersion = available,
        updateProgressPercent = percent,
        updateReadyToInstall = ready,
      )
    }
  }

  observe(updateChild.events, name = "app_update_events") { childEvent ->
    when (childEvent) {
      is AppUpdateContract.Effect.UpdateInstalled -> {
        update {
          copy(
            updateAvailableVersion = null,
            updateProgressPercent = null,
            updateReadyToInstall = false,
          )
        }
        emitEvent(WeatherEvent.ShowMessage("Updated to ${childEvent.versionName}"))
      }
    }
  }

  // Port 5 (Session Provider): toggle Guest <-> Authenticated session.
  on<WeatherAction.ToggleSession> {
    val signedIn = currentState.sessionDisplayName != null
    task(key = "toggle_session", mode = TaskMode.Drop) {
      if (signedIn) {
        ports.sessionProvider.signOut()
      } else {
        ports.sessionProvider.signInDemoUser(displayName = "Maya Lin", email = "maya@ekamweather.dev")
      }
    }
  }

  // Port 8 (Feature Flags): live QA override toggle.
  on<WeatherAction.SetFeatureFlag> { action ->
    task(key = "flag_${action.key}", mode = TaskMode.Latest) {
      ports.featureFlags.setOverride(action.key, action.enabled)
    }
  }

  // Port 10 (Connectivity): toggle simulated offline mode.
  on<WeatherAction.ToggleSimulatedOffline> {
    val nextOffline = !currentState.isOffline
    task(key = "toggle_offline", mode = TaskMode.Latest) {
      ports.connectivity.setSimulatedOffline(nextOffline)
    }
  }

  // Port 9 (Experiments): cycle forced A/B variant override.
  on<WeatherAction.CycleHeroVariant> {
    val nextVariant = when (currentState.heroVariant) {
      WeatherHeroVariant.Detailed -> WeatherHeroVariant.Compact
      WeatherHeroVariant.Compact -> WeatherHeroVariant.Detailed
    }
    task(key = "cycle_experiment", mode = TaskMode.Latest) {
      ports.experiments.forceVariant(WeatherExperiments.HeroLayout, nextVariant)
    }
  }

  on<WeatherAction.SetPortsSheetOpen> { action ->
    update { copy(portsSheetOpen = action.open) }
  }

  // Port 12 (In-App Updates): delegate to owned child store.
  on<WeatherAction.StartAppUpdate> {
    updateChild.dispatch(AppUpdateContract.Intent.StartUpdate(UpdateMode.Flexible))
  }
  on<WeatherAction.CompleteAppUpdate> {
    updateChild.dispatch(AppUpdateContract.Intent.CompleteInstall)
  }
  on<WeatherAction.DismissUpdateBanner> {
    updateChild.dispatch(AppUpdateContract.Intent.DismissBanner)
  }
}
