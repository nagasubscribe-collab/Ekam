package com.example.ekamweather.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ekam.mvi.android.CollectEffects
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.EkamStore
import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.PresetCities
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherReport
import com.example.ekamweather.domain.describeWmoWeatherCode
import com.example.ekamweather.domain.formatTemperature
import com.example.ekamweather.presentation.WeatherEffect
import com.example.ekamweather.presentation.WeatherIntent
import com.example.ekamweather.presentation.WeatherState
import kotlin.math.round

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
  store: EkamStore<WeatherState, WeatherIntent, WeatherEffect>,
) {
  val state by store.collectState()
  val snackbarHostState = remember { SnackbarHostState() }

  store.CollectEffects { effect ->
    when (effect) {
      is WeatherEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Ekam Weather") },
        actions = {
          TextButton(
            onClick = { store.dispatch(WeatherIntent.ToggleUnit) },
            modifier = Modifier.testTag("weather_unit_toggle"),
          ) {
            Text(state.unit.symbol, fontWeight = FontWeight.Bold)
          }
          IconButton(
            onClick = { store.dispatch(WeatherIntent.Refresh) },
            modifier = Modifier.testTag("weather_refresh_button"),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh weather")
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        OutlinedTextField(
          value = state.searchQuery,
          onValueChange = { store.dispatch(WeatherIntent.SearchQueryChanged(it)) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("weather_search_input"),
          singleLine = true,
          label = { Text("Search city (Open-Meteo)") },
          leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
          trailingIcon = {
            if (state.searchQuery.isNotEmpty()) {
              IconButton(onClick = { store.dispatch(WeatherIntent.ClearSearch) }) {
                Icon(Icons.Default.Clear, contentDescription = "Clear search")
              }
            }
          },
        )
      }

      if (state.isSearching) {
        item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
      }

      if (state.searchResults.isNotEmpty()) {
        item {
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
              state.searchResults.forEachIndexed { index, city ->
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weather_search_result_${city.name}")
                    .clickable { store.dispatch(WeatherIntent.SelectCity(city)) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                  Text(city.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                  if (city.region.isNotBlank()) {
                    Text(city.region, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
                if (index < state.searchResults.lastIndex) HorizontalDivider()
              }
            }
          }
        }
      }

      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(PresetCities, key = { it.displayName }) { city ->
            FilterChip(
              selected = state.selectedCity.name == city.name,
              onClick = { store.dispatch(WeatherIntent.SelectCity(city)) },
              label = { Text(city.name) },
              modifier = Modifier.testTag("weather_city_chip_${city.name}"),
            )
          }
        }
      }

      if (state.isLoading) {
        item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
      }

      state.errorMessage?.let { message ->
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("weather_error_card"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = { store.dispatch(WeatherIntent.Refresh) },
                modifier = Modifier.testTag("weather_retry_button"),
              ) {
                Text("Retry")
              }
            }
          }
        }
      }

      state.report?.let { report ->
        item { CurrentWeatherCard(report = report, unit = state.unit) }

        if (report.dailyForecast.isNotEmpty()) {
          item {
            Text(
              text = "5-Day Forecast",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
          }
          items(report.dailyForecast, key = { it.dateIso }) { day ->
            DailyForecastRow(day = day, unit = state.unit)
          }
        }
      }
    }
  }
}

@Composable
private fun CurrentWeatherCard(
  report: WeatherReport,
  unit: TemperatureUnit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("weather_current_card"),
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Text(
        text = report.city.displayName,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = formatTemperature(report.temperatureC, unit),
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Text(
        text = describeWmoWeatherCode(report.weatherCode),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Spacer(modifier = Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Feels like ${formatTemperature(report.feelsLikeC, unit)}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
          text = "Humidity ${report.humidityPercent}%",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
          text = "Wind ${round(report.windSpeedKmh).toInt()} km/h",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
      }
    }
  }
}

@Composable
private fun DailyForecastRow(
  day: DailyForecast,
  unit: TemperatureUnit,
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(day.dateIso, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(
          describeWmoWeatherCode(day.weatherCode),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        text = "${formatTemperature(day.minTempC, unit)} / ${formatTemperature(day.maxTempC, unit)}",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
      )
    }
  }
}
