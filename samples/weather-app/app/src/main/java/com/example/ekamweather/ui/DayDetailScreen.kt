package com.example.ekamweather.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ekam.mvi.android.collectState
import com.ekam.mvi.core.EkamStore
import com.example.ekamweather.domain.describeWmoWeatherCode
import com.example.ekamweather.domain.formatTemperature
import com.example.ekamweather.presentation.WeatherEffect
import com.example.ekamweather.presentation.WeatherIntent
import com.example.ekamweather.presentation.WeatherState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDetailScreen(
  dateIso: String,
  store: EkamStore<WeatherState, WeatherIntent, WeatherEffect>,
  onBack: () -> Unit,
) {
  val state by store.collectState()
  val day = state.report?.dailyForecast?.firstOrNull { it.dateIso == dateIso }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Forecast · $dateIso") },
        navigationIcon = {
          IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("day_detail_back"),
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(16.dp)
        .testTag("day_detail_screen"),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = state.selectedCity.displayName,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
      )
      if (day != null) {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(20.dp)) {
            Text(
              text = describeWmoWeatherCode(day.weatherCode),
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
              text = "High: ${formatTemperature(day.maxTempC, state.unit)}",
              style = MaterialTheme.typography.bodyLarge,
            )
            Text(
              text = "Low: ${formatTemperature(day.minTempC, state.unit)}",
              style = MaterialTheme.typography.bodyLarge,
            )
          }
        }
      } else {
        Text("No forecast data available for $dateIso.")
      }
    }
  }
}
