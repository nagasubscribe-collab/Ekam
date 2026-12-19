package com.example.ekamweather

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ekamweather.domain.WeatherRepository
import com.example.ekamweather.presentation.WeatherViewModel
import com.example.ekamweather.ui.WeatherScreen

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val repository = (application as WeatherApp).weatherRepository

    setContent {
      MaterialTheme {
        val vm: WeatherViewModel = viewModel(factory = weatherViewModelFactory(repository))
        WeatherScreen(store = vm.store)
      }
    }
  }
}

private fun weatherViewModelFactory(
  repository: WeatherRepository,
): ViewModelProvider.Factory =
  object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
      WeatherViewModel(
        repository = repository,
        savedStateHandle = extras.createSavedStateHandle(),
      ) as T
  }
