package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver
import com.ekam.mvi.platform.AnalyticsEvent
import com.ekam.mvi.platform.TrackableIntent
import com.example.ekamweather.domain.PresetCities
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherCity
import com.example.ekamweather.domain.WeatherReport

data class WeatherState(
  val selectedCity: WeatherCity = PresetCities.first(),
  val unit: TemperatureUnit = TemperatureUnit.Celsius,
  val searchQuery: String = "",
  val searchResults: List<WeatherCity> = emptyList(),
  val isSearching: Boolean = false,
  val isLoading: Boolean = false,
  val report: WeatherReport? = null,
  val errorMessage: String? = null,
  // Platform ports state (Ports 5, 8, 9, 10, 12, 13, 14, 15)
  val isOffline: Boolean = false,
  val aiBriefingEnabled: Boolean = WeatherFlags.AiBriefing.defaultValue,
  val fiveDayForecastEnabled: Boolean = WeatherFlags.FiveDayForecast.defaultValue,
  val heroVariant: WeatherHeroVariant = WeatherExperiments.HeroLayout.defaultVariant,
  val sessionDisplayName: String? = null,
  val aiTip: String? = null,
  val aiTipEngine: String? = null,
  val isGeneratingAiTip: Boolean = false,
  val backgroundSyncEnabled: Boolean = false,
  val updateAvailableVersion: String? = null,
  val updateProgressPercent: Int? = null,
  val updateReadyToInstall: Boolean = false,
  val reviewStatusLabel: String? = null,
  val portsSheetOpen: Boolean = false,
) : EkamState

sealed interface WeatherIntent : EkamIntent {
  data object LoadCurrent : WeatherIntent
  data object Refresh : WeatherIntent
  data class SearchQueryChanged(val query: String) : WeatherIntent
  data object ClearSearch : WeatherIntent

  /** Implements [TrackableIntent] so [com.ekam.mvi.platform.AnalyticsStoreObserver] tracks automatically. */
  data class SelectCity(val city: WeatherCity) : WeatherIntent, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(
      name = "weather_city_selected",
      params = mapOf("city" to city.name),
    )
  }

  data object ToggleUnit : WeatherIntent, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(name = "weather_unit_toggled")
  }

  // Platform port user actions
  data object GenerateAiTip : WeatherIntent, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(name = "weather_ai_tip_requested")
  }
  data object ToggleSession : WeatherIntent
  data object ToggleBackgroundSync : WeatherIntent
  data class SetFeatureFlag(val key: String, val enabled: Boolean) : WeatherIntent
  data object ToggleSimulatedOffline : WeatherIntent
  data object CycleHeroVariant : WeatherIntent
  data class SetPortsSheetOpen(val open: Boolean) : WeatherIntent
  data class OpenDayDetail(val dateIso: String) : WeatherIntent
  data object StartAppUpdate : WeatherIntent
  data object CompleteAppUpdate : WeatherIntent
  data object DismissUpdateBanner : WeatherIntent

  // Internal async / EventSource / child-store result intents
  data class SearchResultsLoaded(val query: String, val results: List<WeatherCity>) : WeatherIntent
  data class SearchFailed(val message: String) : WeatherIntent
  data class WeatherLoaded(val report: WeatherReport) : WeatherIntent
  data class WeatherLoadFailed(val message: String) : WeatherIntent
  data class PreferencesRestored(val unit: TemperatureUnit?, val backgroundSyncEnabled: Boolean) : WeatherIntent
  data class ConnectivityChanged(val isOffline: Boolean) : WeatherIntent
  data class AiBriefingFlagChanged(val enabled: Boolean) : WeatherIntent
  data class FiveDayFlagChanged(val enabled: Boolean) : WeatherIntent
  data class HeroVariantChanged(val variant: WeatherHeroVariant) : WeatherIntent
  data class SessionChanged(val displayName: String?) : WeatherIntent
  data class AiTipLoaded(val tip: String, val engineName: String) : WeatherIntent
  data class AiTipFailed(val message: String) : WeatherIntent
  data class ReviewEvaluated(val label: String) : WeatherIntent
  data class UpdateChildChanged(
    val availableVersion: String?,
    val progressPercent: Int?,
    val readyToInstall: Boolean,
  ) : WeatherIntent
  data class UpdateCompleted(val versionName: String) : WeatherIntent
}

sealed interface WeatherEffect : EkamEffect {
  data class ShowMessage(val message: String) : WeatherEffect
  data class NavigateToDay(val dateIso: String) : WeatherEffect
}

object WeatherStateSaver : StateSaver<WeatherState> {
  override val schemaVersion: Int = 1

  override fun save(state: WeatherState): Map<String, Any?> = mapOf(
    "city_name" to state.selectedCity.name,
    "city_region" to state.selectedCity.region,
    "city_lat" to state.selectedCity.latitude,
    "city_lon" to state.selectedCity.longitude,
    "unit" to state.unit.name,
  )

  override fun restore(saved: Map<String, Any?>, fallback: WeatherState): WeatherState {
    val name = saved["city_name"] as? String
    val region = saved["city_region"] as? String ?: ""
    val lat = (saved["city_lat"] as? Number)?.toDouble()
    val lon = (saved["city_lon"] as? Number)?.toDouble()
    val restoredCity = if (!name.isNullOrBlank() && lat != null && lon != null) {
      WeatherCity(name = name, region = region, latitude = lat, longitude = lon)
    } else {
      fallback.selectedCity
    }
    val restoredUnit = (saved["unit"] as? String)
      ?.let { runCatching { TemperatureUnit.valueOf(it) }.getOrNull() }
      ?: fallback.unit
    return fallback.copy(
      selectedCity = restoredCity,
      unit = restoredUnit,
    )
  }
}
