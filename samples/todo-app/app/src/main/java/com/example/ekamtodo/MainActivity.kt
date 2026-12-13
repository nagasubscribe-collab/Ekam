package com.example.ekamtodo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ekam.mvi.android.LocalEkamPlatform
import com.ekam.mvi.platform.EkamPlatform
import com.example.ekamtodo.todo.TodoScreen
import com.example.ekamtodo.todo.TodoViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    val platform = (application as TodoApp).ekamPlatform

    setContent {
      CompositionLocalProvider(LocalEkamPlatform provides platform) {
        MaterialTheme {
          val vm: TodoViewModel = viewModel(factory = todoViewModelFactory(platform))
          TodoScreen(store = vm.store)
        }
      }
    }
  }
}

private fun todoViewModelFactory(platform: EkamPlatform): ViewModelProvider.Factory =
  object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
      TodoViewModel(
        platform = platform,
        savedStateHandle = extras.createSavedStateHandle(),
      ) as T
  }
