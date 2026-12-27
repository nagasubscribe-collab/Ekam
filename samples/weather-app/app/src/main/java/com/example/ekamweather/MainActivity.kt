package com.example.ekamweather

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.ekam.mvi.platform.ComposeEkamNavigator
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.presentation.WeatherPlatformPorts
import com.example.ekamweather.presentation.WeatherRoute
import com.example.ekamweather.presentation.WeatherStore
import com.example.ekamweather.presentation.WeatherViewModel
import com.example.ekamweather.presentation.toWeatherPorts
import com.example.ekamweather.ui.DayDetailScreen
import com.example.ekamweather.ui.WeatherRoute as WeatherHomeRoute

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val app = application as WeatherApp
    val repository = app.weatherRepository
    val ports = app.platform.toWeatherPorts()

    setContent {
      MaterialTheme {
        val navController = rememberNavController()
        val navigator = remember(navController) { ComposeEkamNavigator(navController) }
        val vm: WeatherViewModel = viewModel(factory = weatherViewModelFactory(repository, ports))

        NavHost(
          navController = navController,
          startDestination = WeatherRoute.Home.route,
        ) {
          composable(WeatherRoute.Home.route) {
            WeatherHomeRoute(
              viewModel = vm,
              navigator = navigator,
            )
          }
          composable(WeatherRoute.DAY_DETAIL_PATTERN) { backStackEntry ->
            val dateIso = backStackEntry.arguments?.getString("dateIso").orEmpty()
            val state by vm.state.collectAsStateWithLifecycle()
            DayDetailScreen(
              dateIso = dateIso,
              state = state,
              onBack = { navigator.popBackStack() },
            )
          }
        }
      }
    }
  }
}

private fun weatherViewModelFactory(
  repository: WeatherRepository,
  ports: WeatherPlatformPorts,
): ViewModelProvider.Factory =
  object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
      WeatherViewModel(
        weatherStore = WeatherStore(repository = repository, ports = ports),
        ports = ports,
        savedStateHandle = extras.createSavedStateHandle(),
      ) as T
  }
