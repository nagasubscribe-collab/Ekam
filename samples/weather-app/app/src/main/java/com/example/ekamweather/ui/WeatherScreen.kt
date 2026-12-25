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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekam.mvi.android.CollectEvents
import com.ekam.mvi.platform.EkamNavigator
import com.ekam.mvi.platform.NoOpEkamNavigator
import com.example.ekamweather.domain.DailyForecast
import com.example.ekamweather.domain.PresetCities
import com.example.ekamweather.domain.TemperatureUnit
import com.example.ekamweather.domain.WeatherReport
import com.example.ekamweather.domain.describeWmoWeatherCode
import com.example.ekamweather.domain.formatTemperature
import com.example.ekamweather.presentation.WeatherAction
import com.example.ekamweather.presentation.WeatherEvent
import com.example.ekamweather.presentation.WeatherFlags
import com.example.ekamweather.presentation.WeatherHeroVariant
import com.example.ekamweather.presentation.WeatherPlatformPorts
import com.example.ekamweather.presentation.WeatherRoute as WeatherNavRoute
import com.example.ekamweather.presentation.WeatherState
import com.example.ekamweather.presentation.WeatherViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.math.round

@Composable
fun WeatherRoute(
  viewModel: WeatherViewModel,
  navigator: EkamNavigator = NoOpEkamNavigator(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  WeatherScreen(
    state = state,
    events = viewModel.events,
    onAction = viewModel::onAction,
    ports = viewModel.ports,
    navigator = navigator,
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherScreen(
  state: WeatherState,
  onAction: (WeatherAction) -> Unit,
  events: Flow<WeatherEvent> = emptyFlow(),
  ports: WeatherPlatformPorts? = null,
  navigator: EkamNavigator = NoOpEkamNavigator(),
) {
  val snackbarHostState = remember { SnackbarHostState() }

  CollectEvents(events) { event ->
    when (event) {
      is WeatherEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
      is WeatherEvent.NavigateToDay -> navigator.navigate(WeatherNavRoute.DayDetail(event.dateIso))
    }
  }

  if (state.portsSheetOpen) {
    PlatformPortsDialog(
      state = state,
      ports = ports,
      onAction = onAction,
      onDismiss = { onAction(WeatherAction.SetPortsSheetOpen(false)) },
    )
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Ekam Weather")
            state.sessionDisplayName?.let { name ->
              Text(
                text = "Hi, $name",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        actions = {
          TextButton(
            onClick = { onAction(WeatherAction.ToggleUnit) },
            modifier = Modifier.testTag("weather_unit_toggle"),
          ) {
            Text(state.unit.symbol, fontWeight = FontWeight.Bold)
          }
          IconButton(
            onClick = { onAction(WeatherAction.Refresh) },
            modifier = Modifier.testTag("weather_refresh_button"),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh weather")
          }
          IconButton(
            onClick = { onAction(WeatherAction.SetPortsSheetOpen(true)) },
            modifier = Modifier.testTag("weather_ports_button"),
          ) {
            Icon(Icons.Default.Settings, contentDescription = "Platform ports")
          }
        },
      )
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .testTag("weather_list"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (state.isOffline) {
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("weather_offline_banner"),
          ) {
            Text(
              text = "Offline mode active — forecast will auto-refresh on reconnect.",
              modifier = Modifier.padding(12.dp),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
          }
        }
      }

      state.updateAvailableVersion?.let { version ->
        item {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("weather_update_banner"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              val label = when {
                state.updateReadyToInstall -> "Update v$version ready"
                state.updateProgressPercent != null -> "Downloading v$version (${state.updateProgressPercent}%)"
                else -> "Update v$version available"
              }
              Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
              )
              if (state.updateReadyToInstall) {
                TextButton(onClick = { onAction(WeatherAction.CompleteAppUpdate) }) {
                  Text("Install")
                }
              } else if (state.updateProgressPercent == null) {
                TextButton(onClick = { onAction(WeatherAction.StartAppUpdate) }) {
                  Text("Update")
                }
              }
              TextButton(onClick = { onAction(WeatherAction.DismissUpdateBanner) }) {
                Text("Dismiss")
              }
            }
          }
        }
      }

      item {
        OutlinedTextField(
          value = state.searchQuery,
          onValueChange = { onAction(WeatherAction.SearchQueryChanged(it)) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("weather_search_input"),
          singleLine = true,
          label = { Text("Search city (Open-Meteo)") },
          leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
          trailingIcon = {
            if (state.searchQuery.isNotEmpty()) {
              IconButton(onClick = { onAction(WeatherAction.ClearSearch) }) {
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
                    .clickable { onAction(WeatherAction.SelectCity(city)) }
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
              onClick = { onAction(WeatherAction.SelectCity(city)) },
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
                onClick = { onAction(WeatherAction.Refresh) },
                modifier = Modifier.testTag("weather_retry_button"),
              ) {
                Text("Retry")
              }
            }
          }
        }
      }

      state.report?.let { report ->
        item {
          CurrentWeatherCard(
            report = report,
            unit = state.unit,
            variant = state.heroVariant,
            aiBriefingEnabled = state.aiBriefingEnabled,
            aiTip = state.aiTip,
            aiTipEngine = state.aiTipEngine,
            isGeneratingAiTip = state.isGeneratingAiTip,
            onRequestAiTip = { onAction(WeatherAction.GenerateAiTip) },
          )
        }

        if (state.fiveDayForecastEnabled && report.dailyForecast.isNotEmpty()) {
          item {
            Text(
              text = "5-Day Forecast",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
          }
          items(report.dailyForecast, key = { it.dateIso }) { day ->
            DailyForecastRow(
              day = day,
              unit = state.unit,
              onClick = { onAction(WeatherAction.OpenDayDetail(day.dateIso)) },
            )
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
  variant: WeatherHeroVariant,
  aiBriefingEnabled: Boolean,
  aiTip: String?,
  aiTipEngine: String?,
  isGeneratingAiTip: Boolean,
  onRequestAiTip: () -> Unit,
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
        style = if (variant == WeatherHeroVariant.Compact) {
          MaterialTheme.typography.headlineLarge
        } else {
          MaterialTheme.typography.displayMedium
        },
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      Text(
        text = describeWmoWeatherCode(report.weatherCode),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
      )
      if (variant == WeatherHeroVariant.Detailed) {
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
      if (aiBriefingEnabled) {
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
          onClick = onRequestAiTip,
          enabled = !isGeneratingAiTip,
          modifier = Modifier.testTag("weather_ai_tip_button"),
        ) {
          Text(if (isGeneratingAiTip) "Generating on-device tip…" else "AI Outfit Tip")
        }
        aiTip?.let { tip ->
          Spacer(modifier = Modifier.height(8.dp))
          Text(
            text = "$tip (${aiTipEngine.orEmpty()})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.testTag("weather_ai_tip_text"),
          )
        }
      }
    }
  }
}

@Composable
private fun DailyForecastRow(
  day: DailyForecast,
  unit: TemperatureUnit,
  onClick: () -> Unit,
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("weather_day_row_${day.dateIso}")
      .clickable(onClick = onClick),
  ) {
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

@Composable
private fun PlatformPortsDialog(
  state: WeatherState,
  ports: WeatherPlatformPorts?,
  onAction: (WeatherAction) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    modifier = Modifier.testTag("weather_ports_dialog"),
    title = { Text("Ekam 15 Platform Ports") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PortToggleRow(
          label = "AI Outfit Tip Flag",
          checked = state.aiBriefingEnabled,
          tag = "port_toggle_ai_flag",
          onCheckedChange = { onAction(WeatherAction.SetFeatureFlag(WeatherFlags.AiBriefing.key, it)) },
        )
        PortToggleRow(
          label = "5-Day Forecast Flag",
          checked = state.fiveDayForecastEnabled,
          tag = "port_toggle_5day_flag",
          onCheckedChange = { onAction(WeatherAction.SetFeatureFlag(WeatherFlags.FiveDayForecast.key, it)) },
        )
        PortToggleRow(
          label = "Simulate Offline (Connectivity)",
          checked = state.isOffline,
          tag = "port_toggle_offline",
          onCheckedChange = { onAction(WeatherAction.ToggleSimulatedOffline) },
        )
        PortToggleRow(
          label = "Background Sync (WorkManager)",
          checked = state.backgroundSyncEnabled,
          tag = "port_toggle_bg_sync",
          onCheckedChange = { onAction(WeatherAction.ToggleBackgroundSync) },
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Hero A/B: ${state.heroVariant.name}", style = MaterialTheme.typography.bodyMedium)
          TextButton(
            onClick = { onAction(WeatherAction.CycleHeroVariant) },
            modifier = Modifier.testTag("port_cycle_experiment"),
          ) {
            Text("Switch")
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = state.sessionDisplayName?.let { "User: $it" } ?: "Session: Guest",
            style = MaterialTheme.typography.bodyMedium,
          )
          TextButton(
            onClick = { onAction(WeatherAction.ToggleSession) },
            modifier = Modifier.testTag("port_toggle_session"),
          ) {
            Text(if (state.sessionDisplayName != null) "Sign Out" else "Sign In")
          }
        }
        state.reviewStatusLabel?.let { status ->
          Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ports?.let { p ->
          Text(
            text = "Analytics: ${p.analytics.recentEvents.value.size} · " +
              "Crashes: ${p.crashReporter.recentCrashes.value.size} · " +
              "Work jobs: ${p.workScheduler.jobs.value.size}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss, modifier = Modifier.testTag("weather_ports_close")) {
        Text("Close")
      }
    },
  )
}

@Composable
private fun PortToggleRow(
  label: String,
  checked: Boolean,
  tag: String,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(tag),
    )
  }
}
