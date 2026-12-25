package com.example.ekamweather.presentation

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
)

sealed interface WeatherAction {
  data object LoadCurrent : WeatherAction
  data object Refresh : WeatherAction
  data class SearchQueryChanged(val query: String) : WeatherAction
  data object ClearSearch : WeatherAction

  /** Implements [TrackableIntent] so [com.ekam.mvi.platform.AnalyticsStoreObserver] tracks automatically. */
  data class SelectCity(val city: WeatherCity) : WeatherAction, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(
      name = "weather_city_selected",
      params = mapOf("city" to city.name),
    )
  }

  data object ToggleUnit : WeatherAction, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(name = "weather_unit_toggled")
  }

  // Platform port user actions
  data object GenerateAiTip : WeatherAction, TrackableIntent {
    override fun toAnalyticsEvent(): AnalyticsEvent = AnalyticsEvent(name = "weather_ai_tip_requested")
  }
  data object ToggleSession : WeatherAction
  data object ToggleBackgroundSync : WeatherAction
  data class SetFeatureFlag(val key: String, val enabled: Boolean) : WeatherAction
  data object ToggleSimulatedOffline : WeatherAction
  data object CycleHeroVariant : WeatherAction
  data class SetPortsSheetOpen(val open: Boolean) : WeatherAction
  data class OpenDayDetail(val dateIso: String) : WeatherAction
  data object StartAppUpdate : WeatherAction
  data object CompleteAppUpdate : WeatherAction
  data object DismissUpdateBanner : WeatherAction
}

sealed interface WeatherEvent {
  data class ShowMessage(val message: String) : WeatherEvent
  data class NavigateToDay(val dateIso: String) : WeatherEvent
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
