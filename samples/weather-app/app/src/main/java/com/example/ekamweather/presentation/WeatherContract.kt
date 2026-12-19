package com.example.ekamweather.presentation

import com.ekam.mvi.core.EkamEffect
import com.ekam.mvi.core.EkamIntent
import com.ekam.mvi.core.EkamState
import com.ekam.mvi.core.StateSaver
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
) : EkamState

sealed interface WeatherIntent : EkamIntent {
  data object LoadCurrent : WeatherIntent
  data object Refresh : WeatherIntent
  data class SearchQueryChanged(val query: String) : WeatherIntent
  data object ClearSearch : WeatherIntent
  data class SelectCity(val city: WeatherCity) : WeatherIntent
  data object ToggleUnit : WeatherIntent

  // Internal async task result intents
  data class SearchResultsLoaded(val query: String, val results: List<WeatherCity>) : WeatherIntent
  data class SearchFailed(val message: String) : WeatherIntent
  data class WeatherLoaded(val report: WeatherReport) : WeatherIntent
  data class WeatherLoadFailed(val message: String) : WeatherIntent
}

sealed interface WeatherEffect : EkamEffect {
  data class ShowMessage(val message: String) : WeatherEffect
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
